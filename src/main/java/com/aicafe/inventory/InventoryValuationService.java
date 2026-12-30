package com.aicafe.inventory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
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
    private final IngredientRepository ingredients;
    private final InventoryLocationRepository locations;
    private final InventoryStockMovementRepository movements;

    public InventoryValuationService(InventoryCostingSettingsRepository settings,
            InventoryValuationBalanceRepository balances, InventoryValuationEventRepository events,
            IngredientRepository ingredients, InventoryLocationRepository locations,
            InventoryStockMovementRepository movements) {
        this.settings = settings; this.balances = balances; this.events = events;
        this.ingredients = ingredients; this.locations = locations; this.movements = movements;
    }

    @Transactional(readOnly = true)
    public SettingsView settings() {
        InventoryCostingSettings current = currentSettings();
        return new SettingsView(current.getCostingMethod(), current.getBaseCurrency(), current.getEffectiveAt());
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
            if (state == null) return new ValuationView((UUID) row[0], (String) row[1], (String) row[2],
                (UUID) row[3], (String) row[4], ((BigDecimal) row[5]).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP),
                null, null, current.getBaseCurrency(), "UNVALUED", null);
            BigDecimal onHand = row == null ? BigDecimal.ZERO.setScale(QUANTITY_SCALE)
                : ((BigDecimal) row[5]).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
            if (onHand.compareTo(state.getQuantityBase()) != 0)
                return new ValuationView(state.getIngredient().getId(), state.getIngredient().getName(),
                    state.getIngredient().getBaseUnit(), state.getLocation().getId(), state.getLocation().getName(),
                    onHand, null, null, state.getCurrency(), "OUT_OF_SYNC", state.getUpdatedAt());
            return new ValuationView(state.getIngredient().getId(), state.getIngredient().getName(),
                state.getIngredient().getBaseUnit(), state.getLocation().getId(), state.getLocation().getName(),
                onHand, state.getInventoryValue(), state.averageUnitCost(), state.getCurrency(),
                state.getStatus(), state.getUpdatedAt());
        }).toList();
    }

    // Invoked inside the stock-receipt transaction after the ingredient row lock is held.
    @Transactional
    public void applyPricedReceipt(UUID requestId, Ingredient ingredient, InventoryLocation location,
            BigDecimal receivedQuantity, BigDecimal sourceAmount, String sourceCurrency,
            BigDecimal exchangeRate, java.time.LocalDate exchangeRateDate, String exchangeRateSource,
            BigDecimal baseAmount, String reference, String actor) {
        InventoryCostingSettings current = currentSettings();
        BigDecimal afterQuantity = movements.balance(ingredient.getId(), location.getId());
        if (afterQuantity == null) afterQuantity = BigDecimal.ZERO;
        afterQuantity = afterQuantity.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        BigDecimal beforeQuantity = afterQuantity.subtract(receivedQuantity).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        if (beforeQuantity.signum() < 0) return;

        InventoryValuationBalance state = balances.findByIngredient_IdAndLocation_Id(
            ingredient.getId(), location.getId()).orElse(null);
        BigDecimal resultingQuantity;
        BigDecimal resultingValue;
        if (state == null) {
            // A priced first receipt can establish value only when there was no older unvalued stock.
            if (beforeQuantity.signum() != 0) return;
            resultingQuantity = receivedQuantity.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
            resultingValue = baseAmount.setScale(VALUE_SCALE, RoundingMode.HALF_UP);
            state = balances.saveAndFlush(new InventoryValuationBalance(
                ingredient, location, resultingQuantity, resultingValue, current.getBaseCurrency()));
        } else {
            // Never blend a new price into a balance whose quantity is already out of sync.
            if (state.getQuantityBase().compareTo(beforeQuantity) != 0
                    || !state.getCurrency().equals(current.getBaseCurrency())) return;
            resultingQuantity = state.getQuantityBase().add(receivedQuantity).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
            resultingValue = state.getInventoryValue().add(baseAmount).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
            state.applyReceipt(receivedQuantity, baseAmount);
            balances.saveAndFlush(state);
        }
        String fingerprint = fingerprint("RECEIPT_VALUATION|" + requestId + "|" + canonical(receivedQuantity)
            + "|" + canonical(sourceAmount) + "|" + sourceCurrency + "|" + canonical(exchangeRate)
            + "|" + exchangeRateDate + "|" + clean(exchangeRateSource) + "|" + canonical(baseAmount));
        events.saveAndFlush(new InventoryValuationEvent(requestId, fingerprint, ingredient, location,
            receivedQuantity, sourceAmount, sourceCurrency, exchangeRate, exchangeRateDate, exchangeRateSource,
            baseAmount, resultingQuantity, resultingValue, current.getBaseCurrency(), reference, actor));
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
    public void applyCount(UUID requestId, Ingredient ingredient, InventoryLocation location,
            BigDecimal countedQuantity, BigDecimal delta, String reason, String actor) {
        BigDecimal afterQuantity = stockBalance(ingredient, location);
        BigDecimal beforeQuantity = afterQuantity.subtract(delta).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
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
            events.saveAndFlush(new InventoryValuationEvent(inRequest,
                fingerprint(requestId + "|TRANSFER_IN|" + destination.getId() + "|" + canonical(quantity)
                    + "|" + canonical(transferValue)), ingredient, destination, "TRANSFER_IN", quantity,
                transferValue, destinationQuantityAfter, destinationValueAfter, currency, reference, reason, actor));
        } else {
            applyMovementEvent(inRequest, "TRANSFER_IN", ingredient, destination, quantity, transferValue,
                destinationAfter, destinationValueAfter, destinationState, reason, reference, actor);
        }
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
        events.saveAndFlush(new InventoryValuationEvent(requestId, fingerprint, ingredient, location, eventType,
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
        InventoryValuationEvent event = events.saveAndFlush(new InventoryValuationEvent(command.requestId(),
            fingerprint, ingredient, location, onHand, value, current.getBaseCurrency(), command.reference(),
            command.reason(), actor));
        InventoryValuationBalance state = balances.saveAndFlush(new InventoryValuationBalance(
            ingredient, location, onHand, value, current.getBaseCurrency()));
        return new ValuationView(ingredient.getId(), ingredient.getName(), ingredient.getBaseUnit(), location.getId(),
            location.getName(), state.getQuantityBase(), state.getInventoryValue(), state.averageUnitCost(),
            state.getCurrency(), state.getStatus(), state.getUpdatedAt());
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
                e.getLocation().getId(), e.getLocation().getName(), onHand, null, null, state.getCurrency(),
                "OUT_OF_SYNC", state.getUpdatedAt());
        return new ValuationView(e.getIngredient().getId(), e.getIngredient().getName(), e.getIngredient().getBaseUnit(),
            e.getLocation().getId(), e.getLocation().getName(), onHand, state.getInventoryValue(),
            state.averageUnitCost(), state.getCurrency(), state.getStatus(), state.getUpdatedAt());
    }
    private static String key(UUID ingredient, UUID location) { return ingredient + "|" + location; }
    private static String canonical(BigDecimal v) { return v == null ? "null" : v.stripTrailingZeros().toPlainString(); }
    private static String clean(String v) { return v == null ? "" : v.trim(); }
    private static String fingerprint(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public record OpeningCommand(UUID requestId, UUID ingredientId, UUID locationId,
        BigDecimal confirmedQuantity, BigDecimal totalValue, String reference, String reason) {}
    public record SettingsView(String costingMethod, String baseCurrency, java.time.Instant effectiveAt) {}
    public record ValuationView(UUID ingredientId, String ingredientName, String baseUnit, UUID locationId,
        String locationName, BigDecimal onHand, BigDecimal inventoryValue, BigDecimal averageUnitCost,
        String currency, String valuationStatus, java.time.Instant updatedAt) {}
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
