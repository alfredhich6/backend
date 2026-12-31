package com.aicafe.inventory;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posts sale issues only when every recipe ingredient can be issued and valued.
 * Any failed precondition leaves all stock ledgers untouched and records a pending
 * costing state on the completed order.
 */
@Service
public class InventorySaleConsumptionService {
    private static final int SCALE = 9;
    private final IngredientRepository ingredients;
    private final InventoryLocationRepository locations;
    private final InventoryStockMovementRepository movements;
    private final InventoryValuationBalanceRepository valuationBalances;
    private final InventoryValuationService valuation;

    public InventorySaleConsumptionService(IngredientRepository ingredients,
            InventoryLocationRepository locations, InventoryStockMovementRepository movements,
            InventoryValuationBalanceRepository valuationBalances, InventoryValuationService valuation) {
        this.ingredients = ingredients;
        this.locations = locations;
        this.movements = movements;
        this.valuationBalances = valuationBalances;
        this.valuation = valuation;
    }

    @Transactional
    public void consumeForCompletedOrder(CafeOrder order, String actor) {
        if ("POSTED".equals(order.getInventoryCostingStatus())
                || "PARTIALLY_COSTED".equals(order.getInventoryCostingStatus())) return;
        order.markInventoryCostingPending("Checking recipe snapshots, available stock and moving-average valuation", false);

        Map<String, RequiredIssue> required = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        boolean hasRecipeTracking = false;
        for (CafeOrderItem item : order.getItems()) {
            InventoryRecipe recipe = item.getRecipe();
            if (recipe == null || recipe.getLines().isEmpty()) {
                notes.add(item.getItemName() + " × " + item.getQuantity() + ": no recipe snapshot; no ingredient stock was tracked.");
                continue;
            }
            hasRecipeTracking = true;
            if (recipe.getYieldQuantity() == null || recipe.getYieldQuantity().signum() <= 0) {
                notes.add(item.getItemName() + ": saved recipe has an invalid yield; its ingredients were not deducted.");
                continue;
            }
            for (InventoryRecipeLine line : recipe.getLines()) {
                if (line.getStockLocation() == null || line.getIngredient() == null) {
                    notes.add(item.getItemName() + ": a recipe ingredient has no valid source location; that line was not deducted.");
                    continue;
                }
                BigDecimal quantity = line.getQuantityBase()
                    .multiply(BigDecimal.valueOf(item.getQuantity()))
                    .divide(recipe.getYieldQuantity(), SCALE, RoundingMode.HALF_UP);
                if (quantity.signum() <= 0) {
                    notes.add(item.getItemName() + ": a recipe ingredient quantity is below supported stock precision.");
                    continue;
                }
                Ingredient ingredient = line.getIngredient();
                InventoryLocation location = line.getStockLocation();
                String key = key(ingredient.getId(), location.getId());
                RequiredIssue existing = required.get(key);
                if (existing == null) {
                    required.put(key, new RequiredIssue(ingredient.getId(), location.getId(), quantity));
                } else {
                    existing.quantity = existing.quantity.add(quantity).setScale(SCALE, RoundingMode.HALF_UP);
                }
            }
        }
        if (!hasRecipeTracking) {
            order.markInventoryCostingNotAssessed(
                "Ingredient inventory tracking is not configured for the sold menu items; no stock was deducted.");
            return;
        }

        // Match every other stock writer: singleton costing-settings lock, then ingredient
        // row locks in stable ID order. This prevents receipts/counts racing the sale issue.
        valuation.lockCostingSettings();
        List<UUID> ingredientIds = required.values().stream().map(r -> r.ingredientId).distinct()
            .sorted(Comparator.comparing(UUID::toString)).toList();
        for (UUID ingredientId : ingredientIds) ingredients.lockForStockMovement(ingredientId);

        String currency = valuation.settings().baseCurrency();
        List<PreparedIssue> prepared = new ArrayList<>();
        BigDecimal totalCost = BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP);
        boolean hasValuedCost = false;
        for (RequiredIssue issue : required.values().stream()
                .sorted(Comparator.comparing((RequiredIssue r) -> r.ingredientId.toString())
                    .thenComparing(r -> r.locationId.toString())).toList()) {
            Ingredient ingredient = ingredients.findById(issue.ingredientId).orElse(null);
            InventoryLocation location = locations.findById(issue.locationId).orElse(null);
            if (ingredient == null || !ingredient.isActive() || location == null || !location.isActive()) {
                notes.add("A recipe ingredient or its source location is inactive or missing; that line was not deducted.");
                continue;
            }
            BigDecimal onHand = movements.balance(issue.ingredientId, issue.locationId);
            if (onHand == null) onHand = BigDecimal.ZERO;
            onHand = onHand.max(BigDecimal.ZERO).setScale(SCALE, RoundingMode.HALF_UP);
            BigDecimal issued = issue.quantity.min(onHand).setScale(SCALE, RoundingMode.HALF_UP);
            BigDecimal shortage = issue.quantity.subtract(issued).max(BigDecimal.ZERO)
                .setScale(SCALE, RoundingMode.HALF_UP);
            InventoryValuationBalance state = valuationBalances
                .findByIngredient_IdAndLocation_Id(issue.ingredientId, issue.locationId).orElse(null);
            boolean valuedAndSynchronized = state != null && "VALUED".equals(state.getStatus())
                && currency.equals(state.getCurrency()) && state.getQuantityBase().compareTo(onHand) == 0;
            BigDecimal issueValue = null;
            if (valuedAndSynchronized) {
                BigDecimal averageUnitCost = onHand.signum() > 0 ? state.averageUnitCost() : null;
                if (issued.signum() > 0) {
                    issueValue = issued.compareTo(state.getQuantityBase()) == 0
                        ? state.getInventoryValue().setScale(SCALE, RoundingMode.HALF_UP)
                        : averageUnitCost.multiply(issued).setScale(SCALE, RoundingMode.HALF_UP);
                    if (issueValue.signum() < 0 || issueValue.precision() > 24) {
                        notes.add(ingredient.getName() + " at " + location.getName()
                            + ": stock was issued, but its cost exceeded supported precision and was not posted.");
                        issueValue = null;
                    } else {
                        totalCost = totalCost.add(issueValue).setScale(SCALE, RoundingMode.HALF_UP);
                        hasValuedCost = true;
                    }
                }
                if (shortage.signum() > 0) {
                    if (averageUnitCost == null) {
                        notes.add(ingredient.getName() + " at " + location.getName() + ": "
                            + canonical(shortage) + " " + ingredient.getBaseUnit()
                            + " shortage has no remaining positive-stock average cost; its estimated cost was not posted.");
                    } else {
                        BigDecimal estimatedShortageCost = averageUnitCost.multiply(shortage)
                            .setScale(SCALE, RoundingMode.HALF_UP);
                        if (estimatedShortageCost.signum() >= 0 && estimatedShortageCost.precision() <= 24) {
                            totalCost = totalCost.add(estimatedShortageCost).setScale(SCALE, RoundingMode.HALF_UP);
                            hasValuedCost = true;
                            notes.add(ingredient.getName() + " at " + location.getName() + ": issued "
                                + canonical(issued) + " of " + canonical(issue.quantity) + " "
                                + ingredient.getBaseUnit() + "; " + canonical(shortage) + " shortage was not "
                                + "deducted from stock. Its estimated cost " + currency + " "
                                + canonical(estimatedShortageCost) + " was included in order COGS using the "
                                + "last known moving-average cost " + currency + " "
                                + canonical(averageUnitCost) + " per " + ingredient.getBaseUnit() + ".");
                        } else {
                            notes.add(ingredient.getName() + " at " + location.getName()
                                + ": shortage cost exceeded supported precision and was not posted.");
                        }
                    }
                }
            } else {
                String valuationStatus = state == null ? "UNVALUED" : state.getStatus();
                if (issued.signum() > 0) {
                    notes.add(ingredient.getName() + " at " + location.getName() + ": "
                        + canonical(issued) + " " + ingredient.getBaseUnit()
                        + " was issued from stock, but its cost was not posted because valuation is "
                        + valuationStatus + ".");
                }
                if (shortage.signum() > 0) {
                    notes.add(ingredient.getName() + " at " + location.getName() + ": "
                        + canonical(shortage) + " " + ingredient.getBaseUnit()
                        + " shortage was not deducted from stock or costed because valuation is "
                        + valuationStatus + ".");
                }
            }
            if (issued.signum() > 0)
                prepared.add(new PreparedIssue(issue, ingredient, location, onHand, issued, issueValue));
        }

        String reference = "Order " + order.getPublicId();
        String reason = "Sale consumption for completed order";
        List<InventoryStockMovement> stockIssues = new ArrayList<>();
        for (PreparedIssue item : prepared) {
            UUID operationId = operationId(order.getPublicId(), item.ingredient.getId(), item.location.getId());
            String fingerprint = fingerprint(order.getPublicId() + "|SALE_ISSUE|" + item.ingredient.getId()
                + "|" + item.location.getId() + "|" + canonical(item.issued));
            stockIssues.add(new InventoryStockMovement(operationId, fingerprint, item.ingredient, item.location,
                "SALE_ISSUE", item.issued.negate(), null, null, null, reference, reason, actor));
        }
        if (!stockIssues.isEmpty()) movements.saveAllAndFlush(stockIssues);

        for (PreparedIssue item : prepared) {
            if (item.issueValue == null) continue;
            UUID operationId = operationId(order.getPublicId(), item.ingredient.getId(), item.location.getId());
            valuation.applySaleIssue(operationId, item.ingredient, item.location, item.issued,
                reference, reason, actor);
        }

        boolean fullyCosted = notes.isEmpty() && prepared.size() == required.size()
            && prepared.stream().allMatch(item -> item.issued.compareTo(item.issue.quantity) == 0
                && item.issueValue != null);
        if (fullyCosted) {
            order.markInventoryCostingPosted(totalCost, currency);
        } else {
            if (notes.isEmpty()) notes.add("Some recipe ingredients could not be fully costed.");
            order.markInventoryCostingPartiallyCosted(hasValuedCost ? totalCost : null,
                hasValuedCost ? currency : null, String.join(" ", notes));
        }
    }

    private static String key(UUID ingredientId, UUID locationId) {
        return ingredientId + "|" + locationId;
    }
    private static UUID operationId(UUID orderId, UUID ingredientId, UUID locationId) {
        return UUID.nameUUIDFromBytes((orderId + "|SALE_ISSUE|" + ingredientId + "|" + locationId)
            .getBytes(StandardCharsets.UTF_8));
    }
    private static String canonical(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
    private static String fingerprint(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static final class RequiredIssue {
        private final UUID ingredientId;
        private final UUID locationId;
        private BigDecimal quantity;
        private RequiredIssue(UUID ingredientId, UUID locationId, BigDecimal quantity) {
            this.ingredientId = ingredientId;
            this.locationId = locationId;
            this.quantity = quantity.setScale(SCALE, RoundingMode.HALF_UP);
        }
    }
    private record PreparedIssue(RequiredIssue issue, Ingredient ingredient, InventoryLocation location,
                                 BigDecimal onHand, BigDecimal issued, BigDecimal issueValue) {}
}
