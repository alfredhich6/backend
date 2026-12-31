package com.aicafe.purchasing;

import com.aicafe.finance.Supplier;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "supplier_payments")
public class SupplierPayment {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_id", nullable = false)
    private Supplier supplier;
    @Column(name = "payment_date", nullable = false)
    private LocalDate paymentDate;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, length = 24)
    private String method;
    @Column(nullable = false, precision = 18, scale = 2)
    private BigDecimal amount;
    @Column(length = 120)
    private String reference;
    @Column(length = 1000)
    private String notes;
    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;
    @Column(name = "recorded_by", nullable = false, length = 32)
    private String recordedBy;
    @Column(name = "request_key", nullable = false, unique = true, length = 64)
    private String requestKey;
    @Column(name = "payload_fingerprint", nullable = false, length = 64)
    private String payloadFingerprint;
    @OneToMany(mappedBy = "payment", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("lineNumber ASC")
    private List<SupplierPaymentAllocation> allocations = new ArrayList<>();

    protected SupplierPayment() {}

    public SupplierPayment(Supplier supplier, LocalDate paymentDate, String currency, String method,
            BigDecimal amount, String reference, String notes, String recordedBy,
            String requestKey, String payloadFingerprint) {
        this.supplier = supplier;
        this.paymentDate = paymentDate;
        this.currency = currency;
        this.method = method;
        this.amount = amount.setScale(2, java.math.RoundingMode.HALF_UP);
        this.reference = clean(reference);
        this.notes = clean(notes);
        this.recordedBy = recordedBy;
        this.requestKey = requestKey;
        this.payloadFingerprint = payloadFingerprint;
        this.recordedAt = Instant.now();
    }

    public void addAllocations(List<SupplierPaymentAllocation> lines) {
        if (!allocations.isEmpty()) throw new IllegalStateException("Payment allocations are immutable");
        int number = 1;
        for (SupplierPaymentAllocation line : lines) {
            line.attach(this, number++);
            allocations.add(line);
        }
        BigDecimal allocated = allocations.stream().map(SupplierPaymentAllocation::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, java.math.RoundingMode.HALF_UP);
        if (allocated.compareTo(amount) != 0)
            throw new IllegalArgumentException("The payment amount must equal the total allocated amount");
    }

    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public Supplier getSupplier() { return supplier; }
    public LocalDate getPaymentDate() { return paymentDate; }
    public String getCurrency() { return currency; }
    public String getMethod() { return method; }
    public BigDecimal getAmount() { return amount; }
    public String getReference() { return reference; }
    public String getNotes() { return notes; }
    public Instant getRecordedAt() { return recordedAt; }
    public String getRecordedBy() { return recordedBy; }
    public String getRequestKey() { return requestKey; }
    public String getPayloadFingerprint() { return payloadFingerprint; }
    public List<SupplierPaymentAllocation> getAllocations() { return List.copyOf(allocations); }
}
