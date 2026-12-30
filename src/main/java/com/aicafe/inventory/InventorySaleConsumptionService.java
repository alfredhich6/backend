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
        if ("POSTED".equals(order.getInventoryCostingStatus())) return;
        order.markInventoryCostingPending("Checking recipe snapshots, stock and moving-average valuation", false);

        Map<String, RequiredIssue> required = new LinkedHashMap<>();
        boolean hasRecipeTracking = false;
        boolean hasUnmappedItem = false;
        for (CafeOrderItem item : order.getItems()) {
            InventoryRecipe recipe = item.getRecipe();
            if (recipe == null || recipe.getLines().isEmpty()) {
                hasUnmappedItem = true;
                continue;
            }
            hasRecipeTracking = true;
            if (recipe.getYieldQuantity() == null || recipe.getYieldQuantity().signum() <= 0) {
                order.markInventoryCostingPending("A saved recipe has an invalid batch yield", false);
                return;
            }
            for (InventoryRecipeLine line : recipe.getLines()) {
                if (line.getStockLocation() == null) {
                    order.markInventoryCostingPending("A recipe ingredient has no assigned source stock location", false);
                    return;
                }
                BigDecimal quantity = line.getQuantityBase()
                    .multiply(BigDecimal.valueOf(item.getQuantity()))
                    .divide(recipe.getYieldQuantity(), SCALE, RoundingMode.HALF_UP);
                if (quantity.signum() <= 0) {
                    order.markInventoryCostingPending("A recipe ingredient quantity is below supported stock precision", false);
                    return;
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
        if (hasUnmappedItem) {
            order.markInventoryCostingPending(
                "One or more sold menu items have no recipe snapshot; no stock was deducted.", false);
            return;
        }
        if (required.isEmpty()) {
            order.markInventoryCostingPending("No recipe ingredient quantities were available for this order", false);
            return;
        }

        // Match every other stock writer: singleton costing-settings lock, then ingredient
        // row locks in stable ID order. This prevents receipts/counts racing the preflight.
        valuation.lockCostingSettings();
        List<UUID> ingredientIds = required.values().stream().map(r -> r.ingredientId).distinct()
            .sorted(Comparator.comparing(UUID::toString)).toList();
        for (UUID ingredientId : ingredientIds) ingredients.lockForStockMovement(ingredientId);

        String currency = valuation.settings().baseCurrency();
        List<PreparedIssue> prepared = new ArrayList<>();
        BigDecimal totalCost = BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP);
        for (RequiredIssue issue : required.values().stream()
                .sorted(Comparator.comparing((RequiredIssue r) -> r.ingredientId.toString())
                    .thenComparing(r -> r.locationId.toString())).toList()) {
            Ingredient ingredient = ingredients.findById(issue.ingredientId).orElse(null);
            InventoryLocation location = locations.findById(issue.locationId).orElse(null);
            if (ingredient == null || !ingredient.isActive() || location == null || !location.isActive()) {
                order.markInventoryCostingPending("A recipe ingredient or its source stock location is inactive or missing", true);
                return;
            }
            BigDecimal onHand = movements.balance(issue.ingredientId, issue.locationId);
            if (onHand == null) onHand = BigDecimal.ZERO;
            onHand = onHand.setScale(SCALE, RoundingMode.HALF_UP);
            if (onHand.compareTo(issue.quantity) < 0) {
                order.markInventoryCostingPending("Insufficient stock at " + location.getName()
                    + " for ingredient " + ingredient.getName(), true);
                return;
            }
            InventoryValuationBalance state = valuationBalances
                .findByIngredient_IdAndLocation_Id(issue.ingredientId, issue.locationId).orElse(null);
            if (state == null || !"VALUED".equals(state.getStatus())
                    || !currency.equals(state.getCurrency()) || state.getQuantityBase().compareTo(onHand) != 0) {
                order.markInventoryCostingPending("Moving-average valuation is missing or out of sync for "
                    + ingredient.getName() + " at " + location.getName(), true);
                return;
            }
            BigDecimal issueValue = issue.quantity.compareTo(state.getQuantityBase()) == 0
                ? state.getInventoryValue().setScale(SCALE, RoundingMode.HALF_UP)
                : state.averageUnitCost().multiply(issue.quantity).setScale(SCALE, RoundingMode.HALF_UP);
            if (issueValue.signum() < 0 || issueValue.precision() > 24) {
                order.markInventoryCostingPending("Calculated ingredient cost exceeds supported precision", false);
                return;
            }
            totalCost = totalCost.add(issueValue).setScale(SCALE, RoundingMode.HALF_UP);
            if (totalCost.precision() > 24) {
                order.markInventoryCostingPending("Order cost exceeds supported precision", false);
                return;
            }
            prepared.add(new PreparedIssue(issue, ingredient, location, onHand, issueValue));
        }

        String reference = "Order " + order.getPublicId();
        String reason = "Sale consumption for completed order";
        List<InventoryStockMovement> stockIssues = new ArrayList<>();
        for (PreparedIssue item : prepared) {
            UUID operationId = operationId(order.getPublicId(), item.ingredient.getId(), item.location.getId());
            String fingerprint = fingerprint(order.getPublicId() + "|SALE_ISSUE|" + item.ingredient.getId()
                + "|" + item.location.getId() + "|" + canonical(item.issue.quantity));
            stockIssues.add(new InventoryStockMovement(operationId, fingerprint, item.ingredient, item.location,
                "SALE_ISSUE", item.issue.quantity.negate(), null, null, null, reference, reason, actor));
        }
        movements.saveAllAndFlush(stockIssues);

        for (PreparedIssue item : prepared) {
            UUID operationId = operationId(order.getPublicId(), item.ingredient.getId(), item.location.getId());
            valuation.applySaleIssue(operationId, item.ingredient, item.location, item.issue.quantity,
                reference, reason, actor);
        }
        order.markInventoryCostingPosted(totalCost, currency);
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
                                 BigDecimal onHand, BigDecimal issueValue) {}
}
