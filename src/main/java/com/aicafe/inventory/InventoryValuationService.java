package com.aicafe.inventory;

import com.aicafe.finance.AccountingInventoryAdjustmentPostingService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Currency;
import java.util.Locale;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryValuationService {
    private static final int QUANTITY_SCALE = 9;
    private static final int VALUE_SCALE = 9;
    private final InventoryCostingSettingsRepository settings;
    private final InventoryValuationBalanceRepository balances;
    private final InventoryValuationEventRepository events;
    private final InventoryReceiptCostComponentRepository receiptCostComponents;
    private final InventoryCurrencyChangeEventRepository currencyChanges;
    private final IngredientRepository ingredients;
    private final InventoryLocationRepository locations;
    private final InventoryStockMovementRepository movements;
    private final AccountingInventoryAdjustmentPostingService accountingAdjustments;

    public InventoryValuationService(InventoryCostingSettingsRepository settings,
            InventoryValuationBalanceRepository balances, InventoryValuationEventRepository events,
            InventoryReceiptCostComponentRepository receiptCostComponents,
            InventoryCurrencyChangeEventRepository currencyChanges, IngredientRepository ingredients, InventoryLocationRepository locations,
            InventoryStockMovementRepository movements, AccountingInventoryAdjustmentPostingService accountingAdjustments) {
        this.settings = settings; this.balances = balances; this.events = events;
        this.receiptCostComponents = receiptCostComponents;
        this.currencyChanges = currencyChanges; this.ingredients = ingredients; this.locations = locations; this.movements = movements;
        this.accountingAdjustments = accountingAdjustments;
    }

    @Transactional(readOnly = true)
    public boolean hasReceiptValuation(UUID requestId) { return events.findByRequestId(requestId).isPresent(); }
    public BigDecimal receiptValuationBaseAmount(UUID requestId) {
        return events.findByRequestId(requestId).map(InventoryValuationEvent::getBaseAmount).orElse(null);
    }

    public SettingsView settings() {
        InventoryCostingSettings current = currentSettings();
        return new SettingsView(current.getCostingMethod(), current.getBaseCurrency(), current.getEffectiveAt());
    }

    // All stock-writing transactions acquire this singleton lock before an ingredient lock.
    // A currency change acquires the same lock first, preventing concurrent receipts/counts
    // from committing values in the previous currency after the conversion.
    @Transactional
    public void lockCostingSettings() {
        settings.lockCurrent();
        currentSettings();
    }

    @Transactional
    public CurrencyChangeView changeBaseCurrency(CurrencyChangeCommand command, String actor) {
        String expectedCurrency = clean(command.expectedCurrentCurrency()).toUpperCase(Locale.ROOT);
        String newCurrency = clean(command.newCurrency()).toUpperCase(Locale.ROOT);
        validateCurrency(expectedCurrency);
        validateCurrency(newCurrency);
        if (expectedCurrency.equals(newCurrency))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The new base currency must differ from the current currency");
        BigDecimal rate = command.exchangeRateToNewBase();
        if (rate == null || rate.signum() <= 0 || rate.scale() > 12 || rate.precision() > 24)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a positive exchange rate with at most 12 decimal places");
        if (command.exchangeRateDate() == null || command.exchangeRateDate().isAfter(LocalDate.now()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exchange-rate date is required and cannot be in the future");
        String source = clean(command.exchangeRateSource());
        String reason = clean(command.reason());
        if (source.isBlank() || source.length() > 200 || reason.isBlank() || reason.length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exchange-rate source and reason are required");
        rate = rate.setScale(12, RoundingMode.HALF_UP);
        String requestFingerprint = fingerprint(expectedCurrency + "|" + newCurrency + "|"
            + canonical(rate) + "|" + command.exchangeRateDate() + "|" + source + "|" + reason);

        var existing = currencyChanges.findByRequestId(command.requestId());
        if (existing.isPresent()) {
            if (!existing.get().getRequestFingerprint().equals(requestFingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Request ID was already used for a different currency change");
            return CurrencyChangeView.from(existing.get());
        }

        // Lock order is settings row first, then ingredient rows in stable ID order.
        settings.lockCurrent();
        InventoryCostingSettings current = currentSettings();
        if (!current.getBaseCurrency().equals(expectedCurrency))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The base currency has changed since this form was loaded; refresh and review the current balances");

        for (Ingredient ingredient : ingredients.findAllByOrderByIdAsc())
            ingredients.lockForStockMovement(ingredient.getId());

        existing = currencyChanges.findByRequestId(command.requestId());
        if (existing.isPresent()) {
            if (!existing.get().getRequestFingerprint().equals(requestFingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Request ID was already used for a different currency change");
            return CurrencyChangeView.from(existing.get());
        }
        if (!currentSettings().getBaseCurrency().equals(expectedCurrency))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The base currency changed; refresh and retry");

        Map<String, Object[]> stock = movements.balances().stream().collect(Collectors.toMap(
            row -> key((UUID) row[0], (UUID) row[3]), row -> row));
        List<InventoryValuationBalance> valuationRows = balances.findAll();
        Map<String, InventoryValuationBalance> valued = valuationRows.stream()
            .collect(Collectors.toMap(b -> key(b.getIngredient().getId(), b.getLocation().getId()), b -> b));

        // Do not convert a partial/unknown valuation. The Manager must reconcile all stock
        // quantities and establish evidence-backed values before changing the base currency.
        for (Object[] row : stock.values()) {
            BigDecimal onHand = ((BigDecimal) row[5]).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
            if (onHand.signum() == 0) continue;
            InventoryValuationBalance state = valued.get(key((UUID) row[0], (UUID) row[3]));
            if (state == null)
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Base currency cannot change while on-hand stock has no supported valuation; value or reconcile every affected ingredient and location first");
            if (state.getQuantityBase().compareTo(onHand) != 0 || !state.getCurrency().equals(expectedCurrency)
                    || !"VALUED".equals(state.getStatus()))
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Base currency cannot change while an inventory valuation is out of sync; reconcile the affected stock first");
        }
        for (InventoryValuationBalance state : valuationRows) {
            Object[] row = stock.get(key(state.getIngredient().getId(), state.getLocation().getId()));
            BigDecimal onHand = row == null ? BigDecimal.ZERO.setScale(QUANTITY_SCALE)
                : ((BigDecimal) row[5]).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
            if (state.getQuantityBase().compareTo(onHand) != 0 || !state.getCurrency().equals(expectedCurrency)
                    || !"VALUED".equals(state.getStatus()))
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Base currency cannot change while an inventory valuation is out of sync; reconcile the affected stock first");
        }

        Instant effectiveAt = Instant.now();
        String reference = "Currency change " + command.requestId();
        int revalued = 0;
        for (InventoryValuationBalance state : valuationRows) {
            BigDecimal oldValue = state.getInventoryValue();
            BigDecimal newValue = oldValue.multiply(rate).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
            if (newValue.signum() < 0 || newValue.precision() > 24)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Converted inventory value exceeds supported precision");
            UUID eventRequestId = UUID.nameUUIDFromBytes((command.requestId() + "|BASE_CURRENCY_REVALUATION|"
                + state.getIngredient().getId() + "|" + state.getLocation().getId()).getBytes(StandardCharsets.UTF_8));
            String eventFingerprint = fingerprint(requestFingerprint + "|" + state.getIngredient().getId()
                + "|" + state.getLocation().getId() + "|" + canonical(oldValue) + "|" + canonical(newValue));
            saveAndPostEvent(new InventoryValuationEvent(eventRequestId, eventFingerprint,
                state.getIngredient(), state.getLocation(), oldValue, newValue, state.getQuantityBase(),
                expectedCurrency, newCurrency, rate, command.exchangeRateDate(), source, reference, reason, actor));
            state.revalue(newValue, newCurrency);
            balances.saveAndFlush(state);
            revalued++;
        }

        current.changeBaseCurrency(newCurrency, effectiveAt);
        settings.saveAndFlush(current);
        InventoryCurrencyChangeEvent audit = currencyChanges.saveAndFlush(new InventoryCurrencyChangeEvent(
            command.requestId(), requestFingerprint, expectedCurrency, newCurrency, rate,
            command.exchangeRateDate(), source, reason, actor, effectiveAt, revalued));
        return CurrencyChangeView.from(audit);
    }

    @Transactional(readOnly = true)
    public List<CurrencyChangeView> currencyChangeHistory() {
        return currencyChanges.findTop100ByOrderByRecordedAtDesc().stream().map(CurrencyChangeView::from).toList();
    }

    private void validateCurrency(String code) {
        if (code.length() != 3 || !code.matches("[A-Z]{3}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a three-letter ISO currency code");
        try {
            Currency currency = Currency.getInstance(code);
            if (!currency.getCurrencyCode().equals(code) || "XXX".equals(code))
                throw new IllegalArgumentException("Not a supported currency");
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported ISO currency code");
        }
    }

    @Transactional(readOnly = true)
    public List<ValuationView> balances() {
        InventoryCostingSettings current = currentSettings();
        Map<String, Object[]> stock = movements.balances().stream().collect(Collectors.toMap(
            row -> key((UUID) row[0], (UUID) row[3]), row -> row));
        Map<String, InventoryValuationBalance> valued = balances.findAll().stream()
            .collect(Collectors.toMap(b -> key(b.getIngredient().getId(), b.getLocation().getId()), b -> b));
        java.util.Set<String> keys = new java.util.LinkedHashSet<>();
        keys.addAll(stock.keySet());
        keys.addAll(valued.keySet());
        return keys.stream().map(k -> {
            Object[] row = stock.get(k);
            InventoryValuationBalance state = valued.get(k);
            if (state == null) {
                BigDecimal onHand = ((BigDecimal) row[5]).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
                return new ValuationView((UUID) row[0], (String) row[1], (String) row[2],
                    (UUID) row[3], (String) row[4], onHand, BigDecimal.ZERO.setScale(QUANTITY_SCALE), onHand,
                    null, null, current.getBaseCurrency(), "UNVALUED", null);
            }
            BigDecimal onHand = row == null ? BigDecimal.ZERO.setScale(QUANTITY_SCALE)
                : ((BigDecimal) row[5]).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
            if (onHand.compareTo(state.getQuantityBase()) != 0)
                return new ValuationView(state.getIngredient().getId(), state.getIngredient().getName(),
                    state.getIngredient().getBaseUnit(), state.getLocation().getId(), state.getLocation().getName(),
                    onHand, state.getQuantityBase(), onHand.subtract(state.getQuantityBase()).max(BigDecimal.ZERO),
                    null, null, state.getCurrency(), "OUT_OF_SYNC", state.getUpdatedAt());
            return new ValuationView(state.getIngredient().getId(), state.getIngredient().getName(),
                state.getIngredient().getBaseUnit(), state.getLocation().getId(), state.getLocation().getName(),
                onHand, onHand, BigDecimal.ZERO.setScale(QUANTITY_SCALE), state.getInventoryValue(),
                state.averageUnitCost(), state.getCurrency(), state.getStatus(), state.getUpdatedAt());
        }).toList();
    }

    // Invoked inside the stock-receipt transaction after the ingredient row lock is held.
    @Transactional
    public boolean applyPricedReceipt(UUID requestId, Ingredient ingredient, InventoryLocation location,
            BigDecimal receivedQuantity, BigDecimal sourceAmount, String sourceCurrency,
            BigDecimal exchangeRate, java.time.LocalDate exchangeRateDate, String exchangeRateSource,
            BigDecimal baseAmount, String reference, String actor) {
        InventoryCostingSettings current = currentSettings();
        BigDecimal afterQuantity = movements.balance(ingredient.getId(), location.getId());
        if (afterQuantity == null) afterQuantity = BigDecimal.ZERO;
        afterQuantity = afterQuantity.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        BigDecimal beforeQuantity = afterQuantity.subtract(receivedQuantity).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        if (beforeQuantity.signum() < 0) return false;

        InventoryValuationBalance state = balances.findByIngredient_IdAndLocation_Id(
            ingredient.getId(), location.getId()).orElse(null);
        BigDecimal resultingQuantity;
        BigDecimal resultingValue;
        if (state == null) {
            // A priced first receipt can establish value only when there was no older unvalued stock.
            if (beforeQuantity.signum() != 0) return false;
            resultingQuantity = receivedQuantity.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
            resultingValue = baseAmount.setScale(VALUE_SCALE, RoundingMode.HALF_UP);
            state = balances.saveAndFlush(new InventoryValuationBalance(
                ingredient, location, resultingQuantity, resultingValue, current.getBaseCurrency()));
        } else {
            // Never blend a new price into a balance whose quantity is already out of sync.
            if (state.getQuantityBase().compareTo(beforeQuantity) != 0
                    || !state.getCurrency().equals(current.getBaseCurrency())) return false;
            resultingQuantity = state.getQuantityBase().add(receivedQuantity).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
            resultingValue = state.getInventoryValue().add(baseAmount).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
            state.applyReceipt(receivedQuantity, baseAmount);
            balances.saveAndFlush(state);
        }
        String fingerprint = fingerprint("RECEIPT_VALUATION|" + requestId + "|" + canonical(receivedQuantity)
            + "|" + canonical(sourceAmount) + "|" + sourceCurrency + "|" + canonical(exchangeRate)
            + "|" + exchangeRateDate + "|" + clean(exchangeRateSource) + "|" + canonical(baseAmount));
        saveAndPostEvent(new InventoryValuationEvent(requestId, fingerprint, ingredient, location,
            receivedQuantity, sourceAmount, sourceCurrency, exchangeRate, exchangeRateDate, exchangeRateSource,
            baseAmount, resultingQuantity, resultingValue, current.getBaseCurrency(), reference, actor));
        receiptCostComponents.saveAndFlush(new InventoryReceiptCostComponent(requestId, requestId, requestId,
            ingredient, location, "RECEIPT_BASE_COST", receivedQuantity, baseAmount,
            current.getBaseCurrency(), reference, actor));
        return true;
    }

    @Transactional
    public void applyWaste(UUID requestId, Ingredient ingredient, InventoryLocation location,
            BigDecimal quantity, String reason, String reference, String actor) {
        BigDecimal afterQuantity = stockBalance(ingredient, location);
        BigDecimal beforeQuantity = afterQuantity.add(quantity).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        InventoryValuationBalance state = currentBalance(ingredient, location);
        if (!isSynchronized(state, beforeQuantity)) return;
        BigDecimal cost = issueValue(state, quantity);
        BigDecimal resultingValue = state.getInventoryValue().subtract(cost).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        if (resultingValue.signum() < 0) return;
        applyMovementEvent(requestId, "WASTE", ingredient, location, quantity.negate(), cost.negate(),
            afterQuantity, resultingValue, state, reason, reference, actor);
    }

    @Transactional
    public void applySaleIssue(UUID requestId, Ingredient ingredient, InventoryLocation location,
            BigDecimal quantity, String reference, String reason, String actor) {
        BigDecimal afterQuantity = stockBalance(ingredient, location);
        BigDecimal beforeQuantity = afterQuantity.add(quantity).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        InventoryValuationBalance state = currentBalance(ingredient, location);
        if (!isSynchronized(state, beforeQuantity) || quantity.signum() <= 0
                || quantity.compareTo(state.getQuantityBase()) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Stock or moving-average valuation changed while completing the order; no sale issue was posted");
        }
        BigDecimal cost = issueValue(state, quantity);
        BigDecimal resultingValue = state.getInventoryValue().subtract(cost).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        if (resultingValue.signum() < 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Sale issue would make inventory value negative");
        applyMovementEvent(requestId, "SALE_ISSUE", ingredient, location, quantity.negate(), cost.negate(),
            afterQuantity, resultingValue, state, reason, reference, actor);
    }

    @Transactional
    public void applyCount(UUID requestId, Ingredient ingredient, InventoryLocation location,
            BigDecimal countedQuantity, BigDecimal delta, String reason, String actor) {
        BigDecimal afterQuantity = stockBalance(ingredient, location);
        InventoryValuationBalance state = currentBalance(ingredient, location);
        if (state == null || delta.signum() == 0) return;
        BigDecimal valuedQuantity = state.getQuantityBase();
        // A count gain has no purchase-cost evidence. Keep the known valuation snapshot
        // unchanged so the balance is exposed as OUT_OF_SYNC rather than assigning the
        // existing average cost to newly discovered stock.
        if (countedQuantity.compareTo(valuedQuantity) > 0) return;

        BigDecimal valuationQuantityDelta = countedQuantity.subtract(valuedQuantity)
            .setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        BigDecimal valueDelta;
        BigDecimal resultingValue;
        if (countedQuantity.signum() == 0) {
            valueDelta = state.getInventoryValue().negate();
            resultingValue = BigDecimal.ZERO.setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        } else if (valuationQuantityDelta.signum() < 0) {
            BigDecimal removedValuedQuantity = valuationQuantityDelta.negate();
            valueDelta = issueValue(state, removedValuedQuantity).negate();
            resultingValue = state.getInventoryValue().add(valueDelta).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        } else {
            // The physical count now matches the previously valued quantity; no value changes.
            valueDelta = BigDecimal.ZERO.setScale(VALUE_SCALE, RoundingMode.HALF_UP);
            resultingValue = state.getInventoryValue();
        }
        if (resultingValue.signum() < 0) return;
        applyMovementEvent(requestId, "COUNT_ADJUSTMENT", ingredient, location, valuationQuantityDelta, valueDelta,
            countedQuantity, resultingValue, state, reason, null, actor);
    }

    @Transactional
    public void applyTransfer(UUID requestId, Ingredient ingredient, InventoryLocation source,
            InventoryLocation destination, BigDecimal quantity, String reason, String reference, String actor) {
        BigDecimal sourceAfter = stockBalance(ingredient, source);
        BigDecimal destinationAfter = stockBalance(ingredient, destination);
        BigDecimal sourceBefore = sourceAfter.add(quantity).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        BigDecimal destinationBefore = destinationAfter.subtract(quantity).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        InventoryValuationBalance sourceState = currentBalance(ingredient, source);
        InventoryValuationBalance destinationState = currentBalance(ingredient, destination);
        if (!isSynchronized(sourceState, sourceBefore) || destinationBefore.signum() < 0) return;
        if (destinationState == null) {
            // Do not assign a cost to transferred stock if older stock at the destination is unvalued.
            if (destinationBefore.signum() != 0) return;
        } else if (!isSynchronized(destinationState, destinationBefore)) {
            return;
        }
        BigDecimal transferValue = issueValue(sourceState, quantity);
        BigDecimal sourceValueAfter = sourceState.getInventoryValue().subtract(transferValue)
            .setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        if (sourceValueAfter.signum() < 0) return;
        BigDecimal destinationValueAfter = destinationState == null ? transferValue
            : destinationState.getInventoryValue().add(transferValue).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        BigDecimal destinationQuantityAfter = destinationAfter.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        String currency = sourceState.getCurrency();
        UUID outRequest = derivedRequestId(requestId, "TRANSFER_OUT", source.getId());
        UUID inRequest = derivedRequestId(requestId, "TRANSFER_IN", destination.getId());
        applyMovementEvent(outRequest, "TRANSFER_OUT", ingredient, source, quantity.negate(), transferValue.negate(),
            sourceAfter, sourceValueAfter, sourceState, reason, reference, actor);
        if (destinationState == null) {
            InventoryValuationBalance created = new InventoryValuationBalance(ingredient, destination,
                destinationQuantityAfter, destinationValueAfter, currency);
            balances.saveAndFlush(created);
            saveAndPostEvent(new InventoryValuationEvent(inRequest,
                fingerprint(requestId + "|TRANSFER_IN|" + destination.getId() + "|" + canonical(quantity)
                    + "|" + canonical(transferValue)), ingredient, destination, "TRANSFER_IN", quantity,
                transferValue, destinationQuantityAfter, destinationValueAfter, currency, reference, reason, actor));
        } else {
            applyMovementEvent(inRequest, "TRANSFER_IN", ingredient, destination, quantity, transferValue,
                destinationAfter, destinationValueAfter, destinationState, reason, reference, actor);
        }
    }

    @Transactional
    public String supplierInvoiceTaxAdjustmentBlocker(UUID receiptMovementOperationId,
            Ingredient ingredient, InventoryLocation location) {
        lockCostingSettings();
        ingredients.lockForStockMovement(ingredient.getId());
        InventoryValuationEvent receiptEvent = events.findByRequestId(receiptMovementOperationId).orElse(null);
        if (receiptEvent == null || !"RECEIPT_VALUATION".equals(receiptEvent.getEventType())
                || !ingredient.getId().equals(receiptEvent.getIngredient().getId())
                || !location.getId().equals(receiptEvent.getLocation().getId())) {
            return "The linked supplier receipt has no matching immutable Inventory valuation event.";
        }
        List<InventoryValuationEvent> laterEvents = events
            .findAllByIngredient_IdAndLocation_IdAndRecordedAtGreaterThanEqualOrderByRecordedAtAsc(
                ingredient.getId(), location.getId(), receiptEvent.getRecordedAt());
        if (laterEvents.stream().anyMatch(event -> event.getQuantityDelta() != null
                && event.getQuantityDelta().signum() < 0)) {
            return "Stock linked to this receipt has had an issue, waste, count reduction or transfer-out since receipt. The consumed share cannot be reliably separated from remaining stock, so non-recoverable tax stays blocked.";
        }
        InventoryValuationBalance state = currentBalance(ingredient, location);
        BigDecimal onHand = stockBalance(ingredient, location);
        if (state == null || !"VALUED".equals(state.getStatus())
                || !isSynchronized(state, onHand) || onHand.signum() <= 0) {
            return "The linked receipt location does not have a synchronized, valued positive stock balance. Reconcile Inventory before allocating supplier tax.";
        }
        return null;
    }

    @Transactional
    public void applySupplierInvoiceTaxAdjustment(UUID requestId, UUID receiptMovementOperationId,
            Ingredient ingredient, InventoryLocation location, BigDecimal amount, String reference, String actor) {
        if (amount == null || amount.signum() <= 0) return;
        String blocker = supplierInvoiceTaxAdjustmentBlocker(receiptMovementOperationId, ingredient, location);
        if (blocker != null) throw new ResponseStatusException(HttpStatus.CONFLICT, blocker);
        String requestFingerprint = fingerprint("SUPPLIER_INVOICE_NON_RECOVERABLE_TAX|" + requestId
            + "|" + receiptMovementOperationId + "|" + ingredient.getId() + "|" + location.getId()
            + "|" + canonical(amount));
        var existing = events.findByRequestId(requestId);
        if (existing.isPresent()) {
            if (!existing.get().getRequestFingerprint().equals(requestFingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The supplier invoice tax valuation request ID was already used for a different allocation.");
            return;
        }
        InventoryValuationBalance state = currentBalance(ingredient, location);
        BigDecimal quantity = stockBalance(ingredient, location);
        BigDecimal value = state.getInventoryValue().add(amount).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        if (value.signum() < 0 || value.precision() > 24)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Supplier invoice tax exceeds supported inventory valuation limits.");
        InventoryValuationEvent receiptEvent = events.findByRequestId(receiptMovementOperationId).orElseThrow();
        applyMovementEvent(requestId, "SUPPLIER_INVOICE_TAX_ADJUSTMENT", ingredient, location,
            BigDecimal.ZERO.setScale(QUANTITY_SCALE), amount.setScale(VALUE_SCALE, RoundingMode.HALF_UP),
            quantity, value, state, "Non-recoverable supplier invoice tax", reference, actor);
        receiptCostComponents.saveAndFlush(new InventoryReceiptCostComponent(requestId, receiptMovementOperationId,
            requestId, ingredient, location, "NON_RECOVERABLE_SUPPLIER_TAX", receiptEvent.getQuantityDelta(),
            amount, currentSettings().getBaseCurrency(), reference, actor));
    }

    private void applyMovementEvent(UUID requestId, String eventType, Ingredient ingredient, InventoryLocation location,
            BigDecimal quantityDelta, BigDecimal valueDelta, BigDecimal resultingQuantity, BigDecimal resultingValue,
            InventoryValuationBalance state, String reason, String reference, String actor) {
        if (resultingQuantity.signum() < 0 || resultingValue.signum() < 0
                || resultingQuantity.precision() > 18 || resultingValue.precision() > 24)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stock valuation adjustment exceeds supported limits");
        InventoryCostingSettings current = currentSettings();
        if (!state.getCurrency().equals(current.getBaseCurrency())) return;
        String fingerprint = fingerprint(eventType + "|" + requestId + "|" + ingredient.getId() + "|"
            + location.getId() + "|" + canonical(quantityDelta) + "|" + canonical(valueDelta)
            + "|" + canonical(resultingQuantity) + "|" + canonical(resultingValue) + "|" + clean(reason));
        state.applyAdjustment(quantityDelta, valueDelta, resultingQuantity, resultingValue);
        balances.saveAndFlush(state);
        saveAndPostEvent(new InventoryValuationEvent(requestId, fingerprint, ingredient, location, eventType,
            quantityDelta, valueDelta, resultingQuantity, resultingValue, current.getBaseCurrency(),
            reference, reason, actor));
    }

    private InventoryValuationBalance currentBalance(Ingredient ingredient, InventoryLocation location) {
        return balances.findByIngredient_IdAndLocation_Id(ingredient.getId(), location.getId()).orElse(null);
    }
    private BigDecimal stockBalance(Ingredient ingredient, InventoryLocation location) {
        BigDecimal value = movements.balance(ingredient.getId(), location.getId());
        return value == null ? BigDecimal.ZERO.setScale(QUANTITY_SCALE) : value.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
    }
    private boolean isSynchronized(InventoryValuationBalance state, BigDecimal expectedQuantity) {
        return state != null && state.getCurrency().equals(currentSettings().getBaseCurrency())
            && state.getQuantityBase().compareTo(expectedQuantity) == 0;
    }
    private BigDecimal issueValue(InventoryValuationBalance state, BigDecimal quantity) {
        if (quantity.compareTo(state.getQuantityBase()) == 0)
            return state.getInventoryValue().setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        return state.averageUnitCost().multiply(quantity).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
    }
    private UUID derivedRequestId(UUID requestId, String leg, UUID locationId) {
        return UUID.nameUUIDFromBytes((requestId + "|" + leg + "|" + locationId).getBytes(StandardCharsets.UTF_8));
    }

    @Transactional(readOnly = true)
    public List<EventView> events(UUID ingredientId, UUID locationId) {
        return events.findTop200ByIngredient_IdAndLocation_IdOrderByRecordedAtDesc(ingredientId, locationId)
            .stream().map(EventView::from).toList();
    }

    @Transactional
    public ValuationView open(OpeningCommand command, String actor) {
        String fingerprint = fingerprint(command.ingredientId() + "|" + command.locationId() + "|"
            + canonical(command.confirmedQuantity()) + "|" + canonical(command.totalValue()) + "|" + clean(command.reference()) + "|" + clean(command.reason()));
        var existingEvent = events.findByRequestId(command.requestId());
        if (existingEvent.isPresent()) {
            if (!existingEvent.get().getRequestFingerprint().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Request ID was already used for a different valuation");
            return view(existingEvent.get());
        }

        lockCostingSettings();
        ingredients.lockForStockMovement(command.ingredientId());
        Ingredient ingredient = ingredients.findById(command.ingredientId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ingredient not found"));
        if (!ingredient.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Ingredient is inactive");
        InventoryLocation location = locations.findById(command.locationId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory location not found"));
        if (!location.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory location is inactive");

        var replay = events.findByRequestId(command.requestId());
        if (replay.isPresent()) {
            if (!replay.get().getRequestFingerprint().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Request ID was already used for a different valuation");
            return view(replay.get());
        }
        if (balances.findByIngredient_IdAndLocation_Id(ingredient.getId(), location.getId()).isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Opening valuation has already been recorded for this ingredient and location");

        BigDecimal onHand = movements.balance(ingredient.getId(), location.getId());
        if (onHand == null) onHand = BigDecimal.ZERO;
        onHand = onHand.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        if (onHand.compareTo(command.confirmedQuantity()) != 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Confirmed quantity must exactly match current on-hand stock; refresh the stock balance and retry");

        BigDecimal value = command.totalValue().setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        if (value.signum() < 0 || value.precision() > 24)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Opening value is outside supported precision");
        InventoryCostingSettings current = currentSettings();
        InventoryValuationEvent event = saveAndPostEvent(new InventoryValuationEvent(command.requestId(),
            fingerprint, ingredient, location, onHand, value, current.getBaseCurrency(), command.reference(),
            command.reason(), actor));
        InventoryValuationBalance state = balances.saveAndFlush(new InventoryValuationBalance(
            ingredient, location, onHand, value, current.getBaseCurrency()));
        return new ValuationView(ingredient.getId(), ingredient.getName(), ingredient.getBaseUnit(), location.getId(),
            location.getName(), state.getQuantityBase(), state.getQuantityBase(), BigDecimal.ZERO.setScale(QUANTITY_SCALE),
            state.getInventoryValue(), state.averageUnitCost(), state.getCurrency(), state.getStatus(), state.getUpdatedAt());
    }

    @Transactional
    public ValuationView applyCostEvidence(CostEvidenceCommand command, String actor) {
        String expectedBaseCurrency = clean(command.expectedBaseCurrency()).toUpperCase(Locale.ROOT);
        validateCurrency(expectedBaseCurrency);
        String sourceCurrency = clean(command.sourceCurrency()).toUpperCase(Locale.ROOT);
        validateCurrency(sourceCurrency);
        BigDecimal sourceAmount = command.sourceAmount();
        if (sourceAmount == null || sourceAmount.signum() <= 0 || sourceAmount.precision() > 24
                || sourceAmount.scale() > 9)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Evidence amount must be positive and within supported precision");
        String reference = clean(command.reference());
        String reason = clean(command.reason());
        if (reference.length() > 100 || reason.isBlank() || reason.length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A reason is required and the reference must be 100 characters or fewer");

        BigDecimal rate;
        LocalDate rateDate;
        String rateSource;
        if (sourceCurrency.equals(expectedBaseCurrency)) {
            if (command.exchangeRateToBase() != null || command.exchangeRateDate() != null
                    || (command.exchangeRateSource() != null && !command.exchangeRateSource().isBlank()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Base-currency evidence uses an exact 1:1 rate; omit foreign-currency rate fields");
            rate = BigDecimal.ONE;
            rateDate = null;
            rateSource = "BASE_CURRENCY_IDENTITY";
        } else {
            rate = command.exchangeRateToBase();
            rateDate = command.exchangeRateDate();
            rateSource = clean(command.exchangeRateSource());
            if (rate == null || rate.signum() <= 0 || rate.scale() > 12 || rate.precision() > 24
                    || rateDate == null || rateDate.isAfter(LocalDate.now()) || rateSource.isBlank() || rateSource.length() > 200)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Foreign-currency evidence requires a positive rate, a non-future rate date and a source note");
            rate = rate.setScale(12, RoundingMode.HALF_UP);
        }
        String requestFingerprint = fingerprint(expectedBaseCurrency + "|" + command.ingredientId() + "|" + command.locationId() + "|"
            + canonical(command.confirmedOnHandQuantity()) + "|" + sourceCurrency + "|" + canonical(sourceAmount)
            + "|" + canonical(rate) + "|" + rateDate + "|" + rateSource + "|" + reference + "|" + reason);
        var existing = events.findByRequestId(command.requestId());
        if (existing.isPresent()) {
            if (!existing.get().getRequestFingerprint().equals(requestFingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Request ID was already used for a different valuation");
            return view(existing.get());
        }

        lockCostingSettings();
        ingredients.lockForStockMovement(command.ingredientId());
        Ingredient ingredient = ingredients.findById(command.ingredientId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ingredient not found"));
        if (!ingredient.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Ingredient is inactive");
        InventoryLocation location = locations.findById(command.locationId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory location not found"));
        if (!location.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory location is inactive");

        existing = events.findByRequestId(command.requestId());
        if (existing.isPresent()) {
            if (!existing.get().getRequestFingerprint().equals(requestFingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Request ID was already used for a different valuation");
            return view(existing.get());
        }

        InventoryCostingSettings current = currentSettings();
        if (!expectedBaseCurrency.equals(current.getBaseCurrency()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Base currency changed; refresh the valuation and retry");
        BigDecimal onHand = movements.balance(ingredient.getId(), location.getId());
        if (onHand == null) onHand = BigDecimal.ZERO;
        onHand = onHand.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        if (onHand.compareTo(command.confirmedOnHandQuantity()) != 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Confirmed quantity must exactly match current on-hand stock; refresh and retry");

        InventoryValuationBalance state = currentBalance(ingredient, location);
        if (state == null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No prior valuation exists; use the opening valuation workflow for the full on-hand quantity");
        if (!state.getCurrency().equals(current.getBaseCurrency()) || !"VALUED".equals(state.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The existing valuation is not in the current base currency or is not valued");
        BigDecimal unvaluedQuantity = onHand.subtract(state.getQuantityBase()).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        if (unvaluedQuantity.signum() <= 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "There is no additional positive unvalued quantity to value at this location");
        if (unvaluedQuantity.precision() > 18)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Unvalued quantity exceeds supported precision");

        BigDecimal baseAmount = sourceAmount.multiply(rate).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        if (baseAmount.signum() <= 0 || baseAmount.precision() > 24)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Converted evidence value is outside supported precision");
        BigDecimal resultingValue = state.getInventoryValue().add(baseAmount).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        if (resultingValue.precision() > 24)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Resulting inventory value exceeds supported precision");

        state.applyAdjustment(unvaluedQuantity, baseAmount, onHand, resultingValue);
        balances.saveAndFlush(state);
        InventoryValuationEvent event = saveAndPostEvent(new InventoryValuationEvent(command.requestId(),
            requestFingerprint, ingredient, location, unvaluedQuantity, sourceAmount, sourceCurrency, rate,
            rateDate, rateSource, baseAmount, onHand, resultingValue, current.getBaseCurrency(),
            reference, reason, actor));
        return view(event);
    }

    private InventoryValuationEvent saveAndPostEvent(InventoryValuationEvent event) {
        InventoryValuationEvent saved = events.saveAndFlush(event);
        accountingAdjustments.postValuationEvent(saved, saved.getRecordedBy());
        return saved;
    }

    private InventoryCostingSettings currentSettings() {
        return settings.findById(1)
            .orElseThrow(() -> new IllegalStateException("Inventory costing settings have not been initialized"));
    }
    private ValuationView view(InventoryValuationEvent e) {
        InventoryValuationBalance state = balances.findByIngredient_IdAndLocation_Id(
            e.getIngredient().getId(), e.getLocation().getId()).orElseThrow();
        BigDecimal onHand = movements.balance(e.getIngredient().getId(), e.getLocation().getId());
        if (onHand == null) onHand = BigDecimal.ZERO;
        onHand = onHand.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        if (onHand.compareTo(state.getQuantityBase()) != 0)
            return new ValuationView(e.getIngredient().getId(), e.getIngredient().getName(), e.getIngredient().getBaseUnit(),
                e.getLocation().getId(), e.getLocation().getName(), onHand, state.getQuantityBase(),
                onHand.subtract(state.getQuantityBase()).max(BigDecimal.ZERO), null, null, state.getCurrency(),
                "OUT_OF_SYNC", state.getUpdatedAt());
        return new ValuationView(e.getIngredient().getId(), e.getIngredient().getName(), e.getIngredient().getBaseUnit(),
            e.getLocation().getId(), e.getLocation().getName(), onHand, onHand, BigDecimal.ZERO.setScale(QUANTITY_SCALE),
            state.getInventoryValue(), state.averageUnitCost(), state.getCurrency(), state.getStatus(), state.getUpdatedAt());
    }
    private static String key(UUID ingredient, UUID location) { return ingredient + "|" + location; }
    private static String canonical(BigDecimal v) { return v == null ? "null" : v.stripTrailingZeros().toPlainString(); }
    private static String clean(String v) { return v == null ? "" : v.trim(); }
    private static String fingerprint(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public record CurrencyChangeCommand(UUID requestId, String expectedCurrentCurrency, String newCurrency,
        BigDecimal exchangeRateToNewBase, LocalDate exchangeRateDate, String exchangeRateSource, String reason) {}
    public record CurrencyChangeView(UUID requestId, String fromCurrency, String toCurrency,
        BigDecimal exchangeRateToNewBase, LocalDate exchangeRateDate, String exchangeRateSource,
        String reason, String recordedBy, Instant recordedAt, Instant effectiveAt, int revaluedBalanceCount) {
        static CurrencyChangeView from(InventoryCurrencyChangeEvent e) {
            return new CurrencyChangeView(e.getRequestId(), e.getFromCurrency(), e.getToCurrency(),
                e.getExchangeRate(), e.getExchangeRateDate(), e.getExchangeRateSource(), e.getReason(),
                e.getRecordedBy(), e.getRecordedAt(), e.getEffectiveAt(), e.getRevaluedBalanceCount());
        }
    }
    public record CostEvidenceCommand(UUID requestId, UUID ingredientId, UUID locationId,
        String expectedBaseCurrency, BigDecimal confirmedOnHandQuantity, String sourceCurrency, BigDecimal sourceAmount,
        BigDecimal exchangeRateToBase, LocalDate exchangeRateDate, String exchangeRateSource,
        String reference, String reason) {}
    public record OpeningCommand(UUID requestId, UUID ingredientId, UUID locationId,
        BigDecimal confirmedQuantity, BigDecimal totalValue, String reference, String reason) {}
    public record SettingsView(String costingMethod, String baseCurrency, java.time.Instant effectiveAt) {}
    public record ValuationView(UUID ingredientId, String ingredientName, String baseUnit, UUID locationId,
        String locationName, BigDecimal onHand, BigDecimal valuedQuantity, BigDecimal unvaluedQuantity,
        BigDecimal inventoryValue, BigDecimal averageUnitCost, String currency, String valuationStatus,
        java.time.Instant updatedAt) {}
    public record EventView(UUID id, UUID requestId, UUID ingredientId, UUID locationId, String eventType,
        BigDecimal quantityDelta, BigDecimal valueDelta, BigDecimal resultingQuantity, BigDecimal resultingValue,
        String currency, String reference, String reason, String recordedBy, java.time.Instant recordedAt,
        String sourceCurrency, BigDecimal sourceAmount, BigDecimal exchangeRateToBase,
        java.time.LocalDate exchangeRateDate, String exchangeRateSource, BigDecimal baseAmount) {
        static EventView from(InventoryValuationEvent e) {
            return new EventView(e.getId(), e.getRequestId(), e.getIngredient().getId(), e.getLocation().getId(),
                e.getEventType(), e.getQuantityDelta(), e.getValueDelta(), e.getResultingQuantity(),
                e.getResultingValue(), e.getCurrency(), e.getReference(), e.getReason(), e.getRecordedBy(), e.getRecordedAt(),
                e.getSourceCurrency(), e.getSourceAmount(), e.getExchangeRateToBase(), e.getExchangeRateDate(),
                e.getExchangeRateSource(), e.getBaseAmount());
        }
    }
}
