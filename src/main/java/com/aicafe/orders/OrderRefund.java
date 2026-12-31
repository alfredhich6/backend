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
    @Column(nullable = false, precision = 10, scale = 2) private BigDecimal amount;
    @Column(nullable = false, length = 20) private String method;
    @Column(nullable = false, length = 500) private String reason;
    @Column(name = "recorded_by", nullable = false, length = 100) private String recordedBy;
    @Column(name = "recorded_at", nullable = false) private Instant recordedAt;

    protected OrderRefund() {}
    public OrderRefund(CafeOrder order, BigDecimal amount, String method, String reason, String recordedBy) {
        this.id = UUID.randomUUID(); this.order = order; this.amount = amount;
        this.method = method; this.reason = reason; this.recordedBy = recordedBy; this.recordedAt = Instant.now();
    }
    public UUID getId() { return id; }
    public UUID getOrderPublicId() { return order.getPublicId(); }
    public BigDecimal getAmount() { return amount; }
    public String getMethod() { return method; }
    public String getReason() { return reason; }
    public String getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
}
