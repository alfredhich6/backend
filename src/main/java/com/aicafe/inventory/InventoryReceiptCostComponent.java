package com.aicafe.inventory;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Immutable provenance for one cost component attached to a physical receipt.
 * Quantity/value consumption and transfer allocations are recorded separately;
 * this row is never rewritten when stock moves.
 */
@Entity
@Table(name = "inventory_receipt_cost_components",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_receipt_cost_component_request", columnNames = "component_request_id"),
        @UniqueConstraint(name = "uq_receipt_cost_component_event", columnNames = "valuation_event_request_id")
    },
    indexes = {
        @Index(name = "idx_receipt_cost_component_receipt", columnList = "receipt_operation_id, recorded_at")
    })
public class InventoryReceiptCostComponent {
    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "component_request_id", nullable = false, unique = true)
    private UUID componentRequestId;

    @Column(name = "receipt_operation_id", nullable = false)
    private UUID receiptOperationId;

    @Column(name = "valuation_event_request_id", nullable = false, unique = true)
    private UUID valuationEventRequestId;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "ingredient_id", nullable = false)
    private Ingredient ingredient;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id", nullable = false)
    private InventoryLocation location;

    @Column(name = "component_type", nullable = false, length = 40)
    private String componentType;

    @Column(name = "quantity_basis", nullable = false, precision = 18, scale = 9)
    private BigDecimal quantityBasis;

    @Column(name = "base_amount", nullable = false, precision = 24, scale = 9)
    private BigDecimal baseAmount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(length = 100)
    private String reference;

    @Column(name = "recorded_by", nullable = false, length = 100)
    private String recordedBy;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected InventoryReceiptCostComponent() {}

    public InventoryReceiptCostComponent(UUID componentRequestId, UUID receiptOperationId,
            UUID valuationEventRequestId, Ingredient ingredient, InventoryLocation location,
            String componentType, BigDecimal quantityBasis, BigDecimal baseAmount,
            String currency, String reference, String recordedBy) {
        this.componentRequestId = componentRequestId;
        this.receiptOperationId = receiptOperationId;
        this.valuationEventRequestId = valuationEventRequestId;
        this.ingredient = ingredient;
        this.location = location;
        this.componentType = componentType;
        this.quantityBasis = quantityBasis.setScale(9, java.math.RoundingMode.HALF_UP);
        this.baseAmount = baseAmount.setScale(9, java.math.RoundingMode.HALF_UP);
        this.currency = currency;
        this.reference = reference == null || reference.isBlank() ? null : reference.trim();
        this.recordedBy = recordedBy;
        this.recordedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getComponentRequestId() { return componentRequestId; }
    public UUID getReceiptOperationId() { return receiptOperationId; }
    public UUID getValuationEventRequestId() { return valuationEventRequestId; }
    public Ingredient getIngredient() { return ingredient; }
    public InventoryLocation getLocation() { return location; }
    public String getComponentType() { return componentType; }
    public BigDecimal getQuantityBasis() { return quantityBasis; }
    public BigDecimal getBaseAmount() { return baseAmount; }
    public String getCurrency() { return currency; }
    public String getReference() { return reference; }
    public String getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
}
