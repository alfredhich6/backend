package com.aicafe.purchasing;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "purchase_order_receipts")
public class PurchaseOrderReceipt {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_order_id", nullable = false)
    private PurchaseOrder purchaseOrder;
    @Column(name = "request_key", nullable = false, unique = true, length = 100)
    private String requestKey;
    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;
    @Column(length = 120) private String reference;
    @Column(length = 1000) private String notes;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "created_by", nullable = false, length = 32) private String createdBy;
    @OneToMany(mappedBy = "receipt", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PurchaseOrderReceiptLine> lines = new ArrayList<>();

    protected PurchaseOrderReceipt() {}
    public PurchaseOrderReceipt(PurchaseOrder order, String key, String hash, Instant receivedAt,
                                String reference, String notes, String actor) {
        this.purchaseOrder = order; this.requestKey = key; this.requestHash = hash;
        this.receivedAt = receivedAt; this.reference = clean(reference); this.notes = clean(notes);
        this.createdAt = Instant.now(); this.createdBy = actor;
    }
    public void addLine(PurchaseOrderReceiptLine line) { line.attach(this); lines.add(line); }
    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public PurchaseOrder getPurchaseOrder() { return purchaseOrder; }
    public String getRequestKey() { return requestKey; }
    public String getRequestHash() { return requestHash; }
    public Instant getReceivedAt() { return receivedAt; }
    public String getReference() { return reference; }
    public String getNotes() { return notes; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public List<PurchaseOrderReceiptLine> getLines() { return List.copyOf(lines); }
}
