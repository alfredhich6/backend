package com.aicafe.orders;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_refunds")
public class OrderRefund {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private CafeOrder order;
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentMethod method;
    @Column(nullable = false, length = 500)
    private String reason;
    @Column(length = 120)
    private String reference;
    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;
    @Column(name = "recorded_by", nullable = false, length = 32)
    private String recordedBy;
    @Column(name = "request_key", nullable = false, unique = true, length = 64)
    private String requestKey;
    @Column(name = "payload_fingerprint", nullable = false, length = 64)
    private String payloadFingerprint;

    protected OrderRefund() {}

    public OrderRefund(CafeOrder order, BigDecimal amount, PaymentMethod method,
            String reason, String reference, String recordedBy, String requestKey, String payloadFingerprint) {
        this.order = order;
        this.amount = amount.setScale(2, java.math.RoundingMode.HALF_UP);
        this.method = method;
        this.reason = reason.trim();
        this.reference = reference == null || reference.isBlank() ? null : reference.trim();
        this.recordedBy = recordedBy;
        this.requestKey = requestKey;
        this.payloadFingerprint = payloadFingerprint;
        this.recordedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public CafeOrder getOrder() { return order; }
    public BigDecimal getAmount() { return amount; }
    public PaymentMethod getMethod() { return method; }
    public String getReason() { return reason; }
    public String getReference() { return reference; }
    public Instant getRecordedAt() { return recordedAt; }
    public String getRecordedBy() { return recordedBy; }
    public String getRequestKey() { return requestKey; }
    public String getPayloadFingerprint() { return payloadFingerprint; }
}
