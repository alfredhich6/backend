package com.aicafe.orders;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_refunds")
public class OrderRefund {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false) private CafeOrder order;
    @Column(name = "request_id", nullable = false, unique = true) private UUID requestId;
    @Column(name = "request_fingerprint", nullable = false, length = 64) private String requestFingerprint;
    @Column(nullable = false, precision = 10, scale = 2) private BigDecimal amount;
    @Column(name = "tax_amount", nullable = false, precision = 10, scale = 2) private BigDecimal taxAmount = BigDecimal.ZERO;
    @Column(name = "tip_amount", nullable = false, precision = 10, scale = 2) private BigDecimal tipAmount = BigDecimal.ZERO;
    @Column(nullable = false, length = 20) private String method;
    @Column(nullable = false, length = 500) private String reason;
    @Column(name = "recorded_by", nullable = false, length = 100) private String recordedBy;
    @Column(name = "recorded_at", nullable = false) private Instant recordedAt;

    protected OrderRefund() {}
    public OrderRefund(CafeOrder order, UUID requestId, String requestFingerprint,
            BigDecimal amount, BigDecimal taxAmount, BigDecimal tipAmount,
            String method, String reason, String recordedBy) {
        this.id = UUID.randomUUID(); this.order = order; this.requestId = requestId;
        this.requestFingerprint = requestFingerprint; this.amount = amount;
        this.taxAmount = taxAmount; this.tipAmount = tipAmount;
        this.method = method; this.reason = reason; this.recordedBy = recordedBy; this.recordedAt = Instant.now();
    }
    public UUID getId() { return id; }
    public CafeOrder getOrder() { return order; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public UUID getOrderPublicId() { return order.getPublicId(); }
    public Instant getOrderCreatedAt() { return order.getCreatedAt(); }
    public String getOrderSalesCurrency() { return order.getSalesCurrency(); }
    public boolean isOrderTaxConfigured() { return order.isTaxConfigured(); }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public BigDecimal getTipAmount() { return tipAmount; }
    public String getMethod() { return method; }
    public String getReason() { return reason; }
    public String getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
}
