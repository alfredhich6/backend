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
    @Column(name = "event_type", nullable = false, length = 24) private String eventType;
    @Column(name = "quantity_delta", nullable = false, precision = 18, scale = 9) private BigDecimal quantityDelta;
    @Column(name = "value_delta", nullable = false, precision = 24, scale = 9) private BigDecimal valueDelta;
    @Column(name = "resulting_quantity", nullable = false, precision = 18, scale = 9) private BigDecimal resultingQuantity;
    @Column(name = "resulting_value", nullable = false, precision = 24, scale = 9) private BigDecimal resultingValue;
    @Column(nullable = false, length = 3) private String currency;
    @Column(length = 100) private String reference;
    @Column(nullable = false, length = 500) private String reason;
    @Column(name = "recorded_by", nullable = false, length = 100) private String recordedBy;
    @Column(name = "recorded_at", nullable = false) private Instant recordedAt;

    protected InventoryValuationEvent() {}
    public InventoryValuationEvent(UUID requestId, String fingerprint, Ingredient ingredient, InventoryLocation location,
            BigDecimal quantity, BigDecimal value, String currency, String reference, String reason, String actor) {
        this.requestId = requestId; this.requestFingerprint = fingerprint; this.ingredient = ingredient;
        this.location = location; this.eventType = "OPENING_VALUATION"; this.quantityDelta = quantity;
        this.valueDelta = value; this.resultingQuantity = quantity; this.resultingValue = value;
        this.currency = currency; this.reference = clean(reference); this.reason = reason.trim();
        this.recordedBy = actor; this.recordedAt = Instant.now();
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
}
