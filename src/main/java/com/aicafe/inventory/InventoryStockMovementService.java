package com.aicafe.inventory;

import com.aicafe.finance.Supplier;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryStockMovementService {
    private static final int SCALE = 9;
    private final IngredientRepository ingredients;
    private final InventoryLocationRepository locations;
    private final IngredientPurchasePackRepository packs;
    private final IngredientPurchasePriceRepository purchasePrices;
    private final InventoryStockMovementRepository movements;
    private final InventoryValuationService valuation;

    public InventoryStockMovementService(IngredientRepository ingredients, InventoryLocationRepository locations,
            IngredientPurchasePackRepository packs, IngredientPurchasePriceRepository purchasePrices,
            InventoryStockMovementRepository movements, InventoryValuationService valuation) {
        this.ingredients = ingredients;
        this.locations = locations;
        this.packs = packs;
        this.purchasePrices = purchasePrices;
        this.movements = movements;
        this.valuation = valuation;
    }

    @Transactional(readOnly = true)
    public List<BalanceView> balances() {
        return movements.balances().stream().map(row -> new BalanceView(
            (UUID) row[0], (String) row[1], (String) row[2], (UUID) row[3], (String) row[4],
            ((BigDecimal) row[5]).setScale(SCALE, RoundingMode.HALF_UP))).toList();
    }

    @Transactional(readOnly = true)
    public List<MovementView> recent(UUID ingredientId, UUID locationId) {
        return movements.recent(ingredientId, locationId, PageRequest.of(0, 200))
            .stream().map(MovementView::from).toList();
    }

    @Transactional
    public List<MovementView> receive(ReceiptCommand command, String actor) {
        String priceToken = command.purchasePriceId() == null ? "" : "|" + command.purchasePriceId();
        String fxToken = command.exchangeRateToBase() == null && command.exchangeRateDate() == null
                && (command.exchangeRateSource() == null || command.exchangeRateSource().isBlank()) ? ""
                : "|FX|" + canonical(command.exchangeRateToBase()) + "|" + command.exchangeRateDate()
                    + "|" + clean(command.exchangeRateSource());
        String fingerprint = fingerprint("RECEIPT|" + command.purchasePackId() + "|" + command.locationId()
            + "|" + command.packCount().stripTrailingZeros().toPlainString() + "|" + clean(command.reference())
            + priceToken + fxToken);
        List<InventoryStockMovement> replay = replay(command.requestId(), fingerprint);
        if (replay != null) return replay.stream().map(MovementView::from).toList();

        IngredientPurchasePack pack = packs.findById(command.purchasePackId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase pack not found"));
        Ingredient ingredient = requireActiveIngredient(pack.getIngredient().getId());
        List<InventoryStockMovement> afterLock = replay(command.requestId(), fingerprint);
        if (afterLock != null) return afterLock.stream().map(MovementView::from).toList();
        InventoryLocation location = requireActiveLocation(command.locationId());
        Supplier supplier = pack.getSupplier();
        if (!pack.isActive() || !supplier.isActive())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Purchase pack or supplier is inactive");
        IngredientPurchasePrice purchasePrice = null;
        if (command.purchasePriceId() != null) {
            purchasePrice = purchasePrices.findById(command.purchasePriceId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier price record not found"));
            if (!purchasePrice.getPurchasePack().getId().equals(pack.getId()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected supplier price belongs to a different purchase pack");
            if (purchasePrice.getEffectiveDate().isAfter(LocalDate.now()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A future-effective price cannot be linked to a receipt");
        } else if (command.exchangeRateToBase() != null || command.exchangeRateDate() != null
                || command.exchangeRateSource() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An exchange rate can only be supplied with a linked supplier price");
        }
        BigDecimal quantity = command.packCount().multiply(pack.getBaseQuantity()).setScale(SCALE, RoundingMode.HALF_UP);
        if (quantity.signum() <= 0 || quantity.precision() > 18)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Received quantity exceeds supported precision");
        validateEach(quantity, ingredient);
        InventoryStockMovement saved = movements.saveAndFlush(new InventoryStockMovement(
            command.requestId(), fingerprint, ingredient, location, "RECEIPT", quantity, null,
            pack, purchasePrice, command.reference(), null, actor));
        if (purchasePrice != null) {
            String baseCurrency = valuation.settings().baseCurrency();
            BigDecimal sourceAmount = purchasePrice.getPricePerPack().multiply(command.packCount()).setScale(9, RoundingMode.HALF_UP);
            BigDecimal exchangeRate = null;
            LocalDate rateDate = command.exchangeRateDate();
            String rateSource = command.exchangeRateSource();
            BigDecimal baseAmount = null;
            if (purchasePrice.getCurrency().equals(baseCurrency)) {
                if (command.exchangeRateToBase() != null && command.exchangeRateToBase().compareTo(BigDecimal.ONE) != 0)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A base-currency receipt must use an exact 1:1 exchange rate");
                if (rateDate != null || (rateSource != null && !rateSource.isBlank()))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Base-currency receipts do not accept a manual FX date or source");
                exchangeRate = BigDecimal.ONE;
                rateDate = LocalDate.now();
                rateSource = "BASE_CURRENCY_IDENTITY";
                baseAmount = sourceAmount.setScale(9, RoundingMode.HALF_UP);
            } else if (command.exchangeRateToBase() != null) {
                if (command.exchangeRateToBase().signum() <= 0 || command.exchangeRateToBase().scale() > 12
                        || rateDate == null || rateSource == null || rateSource.isBlank())
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Foreign-currency valuation requires a positive exchange rate, rate date, and source note");
                if (rateDate.isAfter(LocalDate.now()))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exchange-rate date cannot be in the future");
                exchangeRate = command.exchangeRateToBase();
                baseAmount = sourceAmount.multiply(exchangeRate).setScale(9, RoundingMode.HALF_UP);
            } else if (rateDate != null || (rateSource != null && !rateSource.isBlank())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exchange-rate date and source require an exchange rate");
            }
            if (baseAmount != null) {
                if (sourceAmount.signum() <= 0 || sourceAmount.precision() > 24 || baseAmount.precision() > 24)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Receipt cost exceeds supported precision");
                valuation.applyPricedReceipt(command.requestId(), ingredient, location, quantity, sourceAmount,
                    purchasePrice.getCurrency(), exchangeRate, rateDate, rateSource, baseAmount, command.reference(), actor);
            }
        }
        return List.of(MovementView.from(saved));
    }

    @Transactional
    public PurchaseOrderReceiptResult receiveFromPurchaseOrder(UUID requestId, UUID purchasePackId,
            UUID locationId, BigDecimal receivedQuantity, String receivedUnit, String sourceCurrency,
            BigDecimal sourceAmount, BigDecimal exchangeRateToBase, LocalDate exchangeRateDate,
            String exchangeRateSource, String reference, String actor) {
        String fingerprint = fingerprint("PURCHASE_ORDER_RECEIPT|" + purchasePackId + "|" + locationId
            + "|" + canonical(receivedQuantity) + "|" + clean(receivedUnit) + "|" + clean(reference));
        List<InventoryStockMovement> existing = replay(requestId, fingerprint);
        IngredientPurchasePack pack = packs.findById(purchasePackId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase pack not found"));
        Ingredient ingredient = requireActiveIngredient(pack.getIngredient().getId());
        List<InventoryStockMovement> afterLock = replay(requestId, fingerprint);
        InventoryLocation location = requireActiveLocation(locationId);
        if (!pack.isActive() || !pack.getSupplier().isActive())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Purchase pack or supplier is inactive");
        if (!pack.getPackUnit().equalsIgnoreCase(clean(receivedUnit)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Received purchase-order unit no longer matches the linked purchase pack");
        if (sourceCurrency == null || !sourceCurrency.matches("[A-Z]{3}") || sourceAmount == null || sourceAmount.signum() < 0
                || sourceAmount.scale() > 9 || sourceAmount.precision() > 24)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Purchase receipt cost evidence is invalid");
        BigDecimal basePerUnit = pack.getBaseQuantity().divide(pack.getPackQuantity(), SCALE, RoundingMode.HALF_UP);
        BigDecimal quantityBase = receivedQuantity.multiply(basePerUnit).setScale(SCALE, RoundingMode.HALF_UP);
        if (receivedQuantity.signum() <= 0 || receivedQuantity.scale() > 6 || quantityBase.signum() <= 0
                || quantityBase.precision() > 18)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Received quantity exceeds supported inventory precision");
        validateEach(quantityBase, ingredient);

        InventoryStockMovement movement;
        if (afterLock == null) {
            movement = movements.saveAndFlush(new InventoryStockMovement(requestId, fingerprint, ingredient,
                location, "RECEIPT", quantityBase, null, pack, null, reference,
                "Supplier delivery posted from purchase order", actor));
        } else {
            movement = afterLock.stream().filter(m -> "RECEIPT".equals(m.getMovementType())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Stock operation ID is already used by another movement"));
        }

        String baseCurrency = valuation.settings().baseCurrency();
        boolean valued = valuation.hasReceiptValuation(requestId);
        boolean laterMovements = afterLock != null
            && movements.existsByIngredient_IdAndLocation_IdAndRecordedAtGreaterThanAndOperationIdNot(
                ingredient.getId(), location.getId(), movement.getRecordedAt(), requestId);
        String note = null;
        BigDecimal baseAmount = null;
        if (!valued && laterMovements) {
            note = "Physical stock was received, but later stock movements have occurred. Automatic backdated valuation is blocked to avoid overstating remaining stock; use Inventory valuation cost-evidence adjustment with a confirmed current on-hand quantity.";
        } else if (!valued && sourceAmount.signum() <= 0) {
            note = "Physical stock was received, but the purchase-order line has no positive recorded unit cost. Inventory value remains unvalued.";
        } else if (!valued && sourceCurrency.equals(baseCurrency)) {
            if (exchangeRateToBase != null || exchangeRateDate != null || (exchangeRateSource != null && !exchangeRateSource.isBlank())) {
                note = "Physical stock was received, but unnecessary FX fields were supplied for a base-currency purchase. Inventory value remains unvalued.";
            } else {
                baseAmount = sourceAmount.setScale(9, RoundingMode.HALF_UP);
                valued = valuation.applyPricedReceipt(requestId, ingredient, location, quantityBase, sourceAmount,
                    sourceCurrency, BigDecimal.ONE, LocalDate.now(), "BASE_CURRENCY_IDENTITY", baseAmount, reference, actor);
                if (!valued) note = "Physical stock was received, but moving-average valuation was not changed because the existing stock valuation is missing or out of sync. Review Inventory valuation before valuing this receipt.";
            }
        } else if (!valued) {
            boolean completeFx = exchangeRateToBase != null && exchangeRateToBase.signum() > 0
                && exchangeRateToBase.scale() <= 12 && exchangeRateDate != null
                && !exchangeRateDate.isAfter(LocalDate.now()) && exchangeRateSource != null
                && !exchangeRateSource.isBlank() && exchangeRateSource.trim().length() <= 200;
            boolean noFx = exchangeRateToBase == null && exchangeRateDate == null
                && (exchangeRateSource == null || exchangeRateSource.isBlank());
            if (completeFx) {
                baseAmount = sourceAmount.multiply(exchangeRateToBase).setScale(9, RoundingMode.HALF_UP);
                valued = valuation.applyPricedReceipt(requestId, ingredient, location, quantityBase, sourceAmount,
                    sourceCurrency, exchangeRateToBase, exchangeRateDate, exchangeRateSource.trim(),
                    baseAmount, reference, actor);
                if (!valued) note = "Physical stock was received, but moving-average valuation was not changed because the existing stock valuation is missing or out of sync. Review Inventory valuation before valuing this receipt.";
            } else if (noFx) {
                note = "Physical stock was received. Inventory value remains unvalued until a documented exchange rate, rate date and source are supplied.";
            } else {
                note = "Physical stock was received, but the supplied FX evidence is incomplete or invalid. Inventory value remains unvalued; correct the evidence and retry valuation.";
            }
        }
        if (valued) {
            baseAmount = valuation.receiptValuationBaseAmount(requestId);
            note = "Physical stock and moving weighted-average inventory value were posted.";
        }
        return new PurchaseOrderReceiptResult(requestId, quantityBase, baseCurrency, valued,
            valued ? baseAmount : null, note);
    }

    @Transactional
    public List<MovementView> manualReceive(ManualReceiptCommand command, String actor) {
        String fingerprint = fingerprint("MANUAL_RECEIPT|" + command.ingredientId() + "|" + command.locationId()
            + "|" + canonical(command.quantityBase()) + "|" + canonical(command.totalValue())
            + "|" + clean(command.reference()) + "|" + clean(command.reason()));
        List<InventoryStockMovement> replay = replay(command.requestId(), fingerprint);
        if (replay != null) return replay.stream().map(MovementView::from).toList();

        Ingredient ingredient = requireActiveIngredient(command.ingredientId());
        List<InventoryStockMovement> afterLock = replay(command.requestId(), fingerprint);
        if (afterLock != null) return afterLock.stream().map(MovementView::from).toList();
        InventoryLocation location = requireActiveLocation(command.locationId());
        BigDecimal quantity = normalizePositive(command.quantityBase(), ingredient);
        String reason = clean(command.reason());
        if (reason.isBlank() || reason.length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A reason is required for a manual stock receipt");

        InventoryStockMovement saved = movements.saveAndFlush(new InventoryStockMovement(
            command.requestId(), fingerprint, ingredient, location, "RECEIPT", quantity, null,
            null, command.reference(), reason, actor));

        if (command.totalValue() != null) {
            BigDecimal totalValue = command.totalValue();
            if (totalValue.signum() <= 0 || totalValue.scale() > 9 || totalValue.precision() > 24)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Known total receipt value must be positive and use the current inventory base currency");
            String currency = valuation.settings().baseCurrency();
            valuation.applyPricedReceipt(command.requestId(), ingredient, location, quantity, totalValue,
                currency, BigDecimal.ONE, LocalDate.now(), "MANUAL_BASE_CURRENCY_ENTRY",
                totalValue, command.reference(), actor);
        }
        return List.of(MovementView.from(saved));
    }

    @Transactional
    public List<MovementView> waste(WasteCommand command, String actor) {
        String fingerprint = fingerprint("WASTE|" + command.ingredientId() + "|" + command.locationId()
            + "|" + canonical(command.quantityBase()) + "|" + clean(command.reason()) + "|" + clean(command.reference()));
        List<InventoryStockMovement> replay = replay(command.requestId(), fingerprint);
        if (replay != null) return replay.stream().map(MovementView::from).toList();

        Ingredient ingredient = requireActiveIngredient(command.ingredientId());
        List<InventoryStockMovement> afterLock = replay(command.requestId(), fingerprint);
        if (afterLock != null) return afterLock.stream().map(MovementView::from).toList();
        InventoryLocation location = requireActiveLocation(command.locationId());
        BigDecimal quantity = normalizePositive(command.quantityBase(), ingredient);
        BigDecimal balance = currentBalance(ingredient, location);
        ensureAvailable(balance, quantity);
        InventoryStockMovement saved = movements.saveAndFlush(new InventoryStockMovement(
            command.requestId(), fingerprint, ingredient, location, "WASTE", quantity.negate(), null,
            null, command.reference(), command.reason(), actor));
        valuation.applyWaste(command.requestId(), ingredient, location, quantity,
            command.reason(), command.reference(), actor);
        return List.of(MovementView.from(saved));
    }

    @Transactional
    public List<MovementView> transfer(TransferCommand command, String actor) {
        String fingerprint = fingerprint("TRANSFER|" + command.ingredientId() + "|" + command.sourceLocationId()
            + "|" + command.destinationLocationId() + "|" + canonical(command.quantityBase())
            + "|" + clean(command.reason()) + "|" + clean(command.reference()));
        List<InventoryStockMovement> replay = replay(command.requestId(), fingerprint);
        if (replay != null) return replay.stream().map(MovementView::from).toList();

        if (command.sourceLocationId().equals(command.destinationLocationId()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Source and destination must be different");
        Ingredient ingredient = requireActiveIngredient(command.ingredientId());
        List<InventoryStockMovement> afterLock = replay(command.requestId(), fingerprint);
        if (afterLock != null) return afterLock.stream().map(MovementView::from).toList();
        InventoryLocation source = requireActiveLocation(command.sourceLocationId());
        InventoryLocation destination = requireActiveLocation(command.destinationLocationId());
        BigDecimal quantity = normalizePositive(command.quantityBase(), ingredient);
        ensureAvailable(currentBalance(ingredient, source), quantity);
        InventoryStockMovement outgoing = new InventoryStockMovement(command.requestId(), fingerprint, ingredient,
            source, "TRANSFER_OUT", quantity.negate(), null, null, command.reference(), command.reason(), actor);
        InventoryStockMovement incoming = new InventoryStockMovement(command.requestId(), fingerprint, ingredient,
            destination, "TRANSFER_IN", quantity, null, null, command.reference(), command.reason(), actor);
        movements.saveAllAndFlush(List.of(outgoing, incoming));
        valuation.applyTransfer(command.requestId(), ingredient, source, destination, quantity,
            command.reason(), command.reference(), actor);
        return movements.findAllByOperationIdOrderByRecordedAtAsc(command.requestId())
            .stream().map(MovementView::from).toList();
    }

    @Transactional
    public List<MovementView> count(CountCommand command, String actor) {
        String fingerprint = fingerprint("COUNT|" + command.ingredientId() + "|" + command.locationId()
            + "|" + canonical(command.countedQuantityBase()) + "|" + clean(command.reason()));
        List<InventoryStockMovement> replay = replay(command.requestId(), fingerprint);
        if (replay != null) return replay.stream().map(MovementView::from).toList();

        Ingredient ingredient = requireActiveIngredient(command.ingredientId());
        List<InventoryStockMovement> afterLock = replay(command.requestId(), fingerprint);
        if (afterLock != null) return afterLock.stream().map(MovementView::from).toList();
        InventoryLocation location = requireActiveLocation(command.locationId());
        BigDecimal counted = normalizeCount(command.countedQuantityBase(), ingredient);
        BigDecimal balance = currentBalance(ingredient, location);
        BigDecimal delta = counted.subtract(balance).setScale(SCALE, RoundingMode.HALF_UP);
        InventoryStockMovement saved = movements.saveAndFlush(new InventoryStockMovement(
            command.requestId(), fingerprint, ingredient, location, "COUNT_ADJUSTMENT", delta,
            counted, null, null, command.reason(), actor));
        valuation.applyCount(command.requestId(), ingredient, location, counted, delta, command.reason(), actor);
        return List.of(MovementView.from(saved));
    }

    private List<InventoryStockMovement> replay(UUID requestId, String fingerprint) {
        List<InventoryStockMovement> existing = movements.findAllByOperationIdOrderByRecordedAtAsc(requestId);
        if (existing.isEmpty()) return null;
        if (existing.stream().anyMatch(m -> !m.getRequestFingerprint().equals(fingerprint)))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Request ID was already used for a different stock operation");
        return existing;
    }

    private Ingredient requireActiveIngredient(UUID id) {
        valuation.lockCostingSettings();
        ingredients.lockForStockMovement(id);
        Ingredient ingredient = ingredients.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ingredient not found"));
        if (!ingredient.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Ingredient is inactive");
        return ingredient;
    }

    private InventoryLocation requireActiveLocation(UUID id) {
        InventoryLocation location = locations.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory location not found"));
        if (!location.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory location is inactive");
        return location;
    }

    private BigDecimal normalizePositive(BigDecimal quantity, Ingredient ingredient) {
        if (quantity == null || quantity.signum() <= 0 || quantity.scale() > SCALE)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Quantity must be positive and use the ingredient base unit");
        validateEach(quantity, ingredient);
        return quantity.setScale(SCALE, RoundingMode.UNNECESSARY);
    }

    private BigDecimal normalizeCount(BigDecimal quantity, Ingredient ingredient) {
        if (quantity == null || quantity.signum() < 0 || quantity.scale() > SCALE)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Counted quantity cannot be negative and must use the ingredient base unit");
        validateEach(quantity, ingredient);
        return quantity.setScale(SCALE, RoundingMode.UNNECESSARY);
    }

    private void validateEach(BigDecimal quantity, Ingredient ingredient) {
        if ("EACH".equals(ingredient.getBaseUnit()) && quantity.stripTrailingZeros().scale() > 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "EACH quantities must be whole numbers");
    }

    private BigDecimal currentBalance(Ingredient ingredient, InventoryLocation location) {
        BigDecimal value = movements.balance(ingredient.getId(), location.getId());
        return value == null ? BigDecimal.ZERO.setScale(SCALE) : value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    private void ensureAvailable(BigDecimal balance, BigDecimal requested) {
        if (balance.compareTo(requested) < 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient stock at the selected location");
    }

    private static String canonical(BigDecimal value) {
        return value == null ? "null" : value.stripTrailingZeros().toPlainString();
    }
    private static String clean(String value) {
        return value == null || value.isBlank() ? "" : value.trim();
    }
    private static String fingerprint(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public record PurchaseOrderReceiptResult(UUID operationId, BigDecimal quantityBase, String baseCurrency, boolean valued, BigDecimal baseValue, String note) {}

    public record ReceiptCommand(UUID requestId, UUID purchasePackId, UUID purchasePriceId, UUID locationId,
            BigDecimal packCount, String reference, BigDecimal exchangeRateToBase,
            LocalDate exchangeRateDate, String exchangeRateSource) {}
    public record ManualReceiptCommand(UUID requestId, UUID ingredientId, UUID locationId,
            BigDecimal quantityBase, BigDecimal totalValue, String reference, String reason) {}
    public record WasteCommand(UUID requestId, UUID ingredientId, UUID locationId, BigDecimal quantityBase, String reason, String reference) {}
    public record TransferCommand(UUID requestId, UUID ingredientId, UUID sourceLocationId, UUID destinationLocationId,
                                  BigDecimal quantityBase, String reason, String reference) {}
    public record CountCommand(UUID requestId, UUID ingredientId, UUID locationId, BigDecimal countedQuantityBase, String reason) {}

    public record BalanceView(UUID ingredientId, String ingredientName, String baseUnit, UUID locationId,
                              String locationName, BigDecimal onHand) {}
    public record MovementView(UUID id, UUID operationId, UUID ingredientId, String ingredientName, String baseUnit,
        UUID locationId, String locationName, String movementType, BigDecimal quantityBase,
        BigDecimal countedQuantityBase, UUID purchasePackId, String purchasePackLabel, String supplierName,
        UUID purchasePriceId, String purchasePriceCurrency, BigDecimal purchasePricePerPack,
        java.time.LocalDate purchasePriceEffectiveDate, String purchasePriceInvoiceReference,
        String reference, String reason, String recordedBy, java.time.Instant recordedAt) {
        static MovementView from(InventoryStockMovement movement) {
            IngredientPurchasePack pack = movement.getPurchasePack();
            IngredientPurchasePrice price = movement.getPurchasePrice();
            return new MovementView(movement.getId(), movement.getOperationId(), movement.getIngredient().getId(),
                movement.getIngredient().getName(), movement.getIngredient().getBaseUnit(), movement.getLocation().getId(),
                movement.getLocation().getName(), movement.getMovementType(), movement.getQuantityBase(),
                movement.getCountedQuantityBase(), pack == null ? null : pack.getId(),
                pack == null ? null : pack.getPackLabel(), pack == null ? null : pack.getSupplier().getName(),
                price == null ? null : price.getId(), price == null ? null : price.getCurrency(),
                price == null ? null : price.getPricePerPack(), price == null ? null : price.getEffectiveDate(),
                price == null ? null : price.getInvoiceReference(), movement.getReference(), movement.getReason(),
                movement.getRecordedBy(), movement.getRecordedAt());
        }
    }
}
