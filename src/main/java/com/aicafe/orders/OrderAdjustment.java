package com.aicafe.orders;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_adjustments")
public class OrderAdjustment {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false) private CafeOrder order;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_item_id") private CafeOrderItem orderItem;
    @Column(name = "adjustment_type", nullable = false, length = 20) private String adjustmentType;
    @Column(nullable = false, length = 20) private String method;
    @Column(name = "input_value", nullable = false, precision = 10, scale = 2) private BigDecimal inputValue;
    @Column(name = "applied_amount", nullable = false, precision = 10, scale = 2) private BigDecimal appliedAmount;
    @Column(name = "amount_before", nullable = false, precision = 10, scale = 2) private BigDecimal amountBefore;
    @Column(name = "amount_after", nullable = false, precision = 10, scale = 2) private BigDecimal amountAfter;
    @Column(nullable = false, length = 500) private String reason;
    @Column(name = "recorded_by", nullable = false, length = 100) private String recordedBy;
    @Column(name = "recorded_at", nullable = false) private Instant recordedAt;

    protected OrderAdjustment() {}
    public OrderAdjustment(CafeOrder order, CafeOrderItem item, String method, BigDecimal inputValue,
            BigDecimal appliedAmount, BigDecimal amountBefore, BigDecimal amountAfter, String reason, String recordedBy) {
        this.id = UUID.randomUUID(); this.order = order; this.orderItem = item;
        this.adjustmentType = "DISCOUNT"; this.method = method; this.inputValue = inputValue;
        this.appliedAmount = appliedAmount; this.amountBefore = amountBefore; this.amountAfter = amountAfter; this.reason = reason;
        this.recordedBy = recordedBy; this.recordedAt = Instant.now();
    }
    public UUID getId() { return id; }
    public UUID getOrderItemId() { return orderItem == null ? null : orderItem.getId(); }
    public String getMethod() { return method; }
    public BigDecimal getInputValue() { return inputValue; }
    public BigDecimal getAppliedAmount() { return appliedAmount; }
    public BigDecimal getAmountBefore() { return amountBefore; }
    public BigDecimal getAmountAfter() { return amountAfter; }
    public String getReason() { return reason; }
    public String getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
}
