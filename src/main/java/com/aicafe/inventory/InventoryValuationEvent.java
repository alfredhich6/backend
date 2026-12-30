package com.aicafe.inventory;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "inventory_valuation_events")
public class InventoryValuationEvent {
    @Id @GeneratedValue private UUID id;
    @Column(name = "request_id", nullable = false, unique = true) private UUID requestId;
    @Column(name = "request_fingerprint", nullable = false, length = 64) private String requestFingerprint;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "ingredient_id", nullable = false) private Ingredient ingredient;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id", nullable = false) private InventoryLocation location;
    @Column(name = "event_type", nullable = false, length = 32) private String eventType;
    @Column(name = "quantity_delta", nullable = false, precision = 18, scale = 9) private BigDecimal quantityDelta;
    @Column(name = "value_delta", nullable = false, precision = 24, scale = 9) private BigDecimal valueDelta;
    @Column(name = "resulting_quantity", nullable = false, precision = 18, scale = 9) private BigDecimal resultingQuantity;
    @Column(name = "resulting_value", nullable = false, precision = 24, scale = 9) private BigDecimal resultingValue;
    @Column(nullable = false, length = 3) private String currency;
    @Column(length = 100) private String reference;
    @Column(nullable = false, length = 500) private String reason;
    @Column(name = "recorded_by", nullable = false, length = 100) private String recordedBy;
    @Column(name = "recorded_at", nullable = false) private Instant recordedAt;
    @Column(name = "source_currency", length = 3) private String sourceCurrency;
    @Column(name = "source_amount", precision = 24, scale = 9) private BigDecimal sourceAmount;
    @Column(name = "exchange_rate_to_base", precision = 24, scale = 12) private BigDecimal exchangeRateToBase;
    @Column(name = "exchange_rate_date") private java.time.LocalDate exchangeRateDate;
    @Column(name = "exchange_rate_source", length = 200) private String exchangeRateSource;
    @Column(name = "base_amount", precision = 24, scale = 9) private BigDecimal baseAmount;

    protected InventoryValuationEvent() {}
    public InventoryValuationEvent(UUID requestId, String fingerprint, Ingredient ingredient, InventoryLocation location,
            BigDecimal quantity, BigDecimal value, String currency, String reference, String reason, String actor) {
        this.requestId = requestId; this.requestFingerprint = fingerprint; this.ingredient = ingredient;
        this.location = location; this.eventType = "OPENING_VALUATION"; this.quantityDelta = quantity;
        this.valueDelta = value; this.resultingQuantity = quantity; this.resultingValue = value;
        this.currency = currency; this.reference = clean(reference); this.reason = reason.trim();
        this.recordedBy = actor; this.recordedAt = Instant.now();
        this.sourceCurrency = null; this.sourceAmount = null; this.exchangeRateToBase = null;
        this.exchangeRateDate = null; this.exchangeRateSource = null; this.baseAmount = value;
    }
    public InventoryValuationEvent(UUID requestId, String fingerprint, Ingredient ingredient, InventoryLocation location,
            BigDecimal quantity, BigDecimal sourceAmount, String sourceCurrency, BigDecimal exchangeRateToBase,
            java.time.LocalDate exchangeRateDate, String exchangeRateSource, BigDecimal baseAmount,
            BigDecimal resultingQuantity, BigDecimal resultingValue, String baseCurrency, String reference, String actor) {
        this.requestId = requestId; this.requestFingerprint = fingerprint; this.ingredient = ingredient;
        this.location = location; this.eventType = "RECEIPT_VALUATION"; this.quantityDelta = quantity;
        this.valueDelta = baseAmount; this.resultingQuantity = resultingQuantity; this.resultingValue = resultingValue;
        this.currency = baseCurrency; this.reference = clean(reference); this.reason = "Priced supplier receipt";
        this.recordedBy = actor; this.recordedAt = Instant.now(); this.sourceCurrency = sourceCurrency;
        this.sourceAmount = sourceAmount; this.exchangeRateToBase = exchangeRateToBase;
        this.exchangeRateDate = exchangeRateDate; this.exchangeRateSource = clean(exchangeRateSource);
        this.baseAmount = baseAmount;
    }
    public InventoryValuationEvent(UUID requestId, String fingerprint, Ingredient ingredient, InventoryLocation location,
            String eventType, BigDecimal quantityDelta, BigDecimal valueDelta,
            BigDecimal resultingQuantity, BigDecimal resultingValue, String currency,
            String reference, String reason, String actor) {
        this.requestId = requestId; this.requestFingerprint = fingerprint; this.ingredient = ingredient;
        this.location = location; this.eventType = eventType; this.quantityDelta = quantityDelta;
        this.valueDelta = valueDelta; this.resultingQuantity = resultingQuantity;
        this.resultingValue = resultingValue; this.currency = currency; this.reference = clean(reference);
        this.reason = reason == null || reason.isBlank() ? eventType : reason.trim();
        this.recordedBy = actor; this.recordedAt = Instant.now();
        this.sourceCurrency = null; this.sourceAmount = null; this.exchangeRateToBase = null;
        this.exchangeRateDate = null; this.exchangeRateSource = null; this.baseAmount = valueDelta;
    }
    public InventoryValuationEvent(UUID requestId, String fingerprint, Ingredient ingredient, InventoryLocation location,
            BigDecimal oldValue, BigDecimal newValue, BigDecimal resultingQuantity, String oldCurrency,
            String newCurrency, BigDecimal exchangeRate, java.time.LocalDate exchangeRateDate,
            String exchangeRateSource, String reference, String reason, String actor) {
        this.requestId = requestId; this.requestFingerprint = fingerprint; this.ingredient = ingredient;
        this.location = location; this.eventType = "BASE_CURRENCY_REVALUATION";
        this.quantityDelta = BigDecimal.ZERO.setScale(9);
        this.valueDelta = newValue.subtract(oldValue).setScale(9, java.math.RoundingMode.HALF_UP);
        this.resultingQuantity = resultingQuantity.setScale(9, java.math.RoundingMode.HALF_UP);
        this.resultingValue = newValue.setScale(9, java.math.RoundingMode.HALF_UP);
        this.currency = newCurrency; this.reference = clean(reference); this.reason = reason.trim();
        this.recordedBy = actor; this.recordedAt = Instant.now();
        this.sourceCurrency = oldCurrency; this.sourceAmount = oldValue.setScale(9, java.math.RoundingMode.HALF_UP);
        this.exchangeRateToBase = exchangeRate; this.exchangeRateDate = exchangeRateDate;
        this.exchangeRateSource = clean(exchangeRateSource); this.baseAmount = this.resultingValue;
    }
    public InventoryValuationEvent(UUID requestId, String fingerprint, Ingredient ingredient, InventoryLocation location,
            BigDecimal quantityDelta, BigDecimal sourceAmount, String sourceCurrency, BigDecimal exchangeRateToBase,
            java.time.LocalDate exchangeRateDate, String exchangeRateSource, BigDecimal baseAmount,
            BigDecimal resultingQuantity, BigDecimal resultingValue, String baseCurrency, String reference,
            String reason, String actor) {
        this.requestId = requestId; this.requestFingerprint = fingerprint; this.ingredient = ingredient;
        this.location = location; this.eventType = "COUNT_GAIN_VALUATION"; this.quantityDelta = quantityDelta;
        this.valueDelta = baseAmount; this.resultingQuantity = resultingQuantity; this.resultingValue = resultingValue;
        this.currency = baseCurrency; this.reference = clean(reference); this.reason = reason.trim();
        this.recordedBy = actor; this.recordedAt = Instant.now(); this.sourceCurrency = sourceCurrency;
        this.sourceAmount = sourceAmount; this.exchangeRateToBase = exchangeRateToBase;
        this.exchangeRateDate = exchangeRateDate; this.exchangeRateSource = clean(exchangeRateSource);
        this.baseAmount = baseAmount;
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public UUID getRequestId() { return requestId; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public Ingredient getIngredient() { return ingredient; }
    public InventoryLocation getLocation() { return location; }
    public String getEventType() { return eventType; }
    public BigDecimal getQuantityDelta() { return quantityDelta; }
    public BigDecimal getValueDelta() { return valueDelta; }
    public BigDecimal getResultingQuantity() { return resultingQuantity; }
    public BigDecimal getResultingValue() { return resultingValue; }
    public String getCurrency() { return currency; }
    public String getReference() { return reference; }
    public String getReason() { return reason; }
    public String getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
    public String getSourceCurrency() { return sourceCurrency; }
    public BigDecimal getSourceAmount() { return sourceAmount; }
    public BigDecimal getExchangeRateToBase() { return exchangeRateToBase; }
    public java.time.LocalDate getExchangeRateDate() { return exchangeRateDate; }
    public String getExchangeRateSource() { return exchangeRateSource; }
    public BigDecimal getBaseAmount() { return baseAmount; }
}
