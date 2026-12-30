package com.aicafe.inventory;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "ingredient_purchase_prices")
public class IngredientPurchasePrice {
    @Id @GeneratedValue private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_pack_id", nullable = false) private IngredientPurchasePack purchasePack;
    @Column(nullable = false, length = 3) private String currency;
    @Column(name = "price_per_pack", nullable = false, precision = 19, scale = 4) private BigDecimal pricePerPack;
    @Column(name = "effective_date", nullable = false) private LocalDate effectiveDate;
    @Column(name = "invoice_reference", length = 100) private String invoiceReference;
    @Column(length = 500) private String notes;
    @Column(name = "recorded_by", nullable = false, length = 100) private String recordedBy;
    @Column(name = "recorded_at", nullable = false) private Instant recordedAt;

    protected IngredientPurchasePrice() {}
    public IngredientPurchasePrice(IngredientPurchasePack purchasePack, String currency, BigDecimal pricePerPack,
                                   LocalDate effectiveDate, String invoiceReference, String notes, String recordedBy) {
        this.purchasePack = purchasePack; this.currency = currency; this.pricePerPack = pricePerPack;
        this.effectiveDate = effectiveDate; this.invoiceReference = clean(invoiceReference);
        this.notes = clean(notes); this.recordedBy = recordedBy; this.recordedAt = Instant.now();
    }
    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    public UUID getId() { return id; }
    public IngredientPurchasePack getPurchasePack() { return purchasePack; }
    public String getCurrency() { return currency; }
    public BigDecimal getPricePerPack() { return pricePerPack; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public String getInvoiceReference() { return invoiceReference; }
    public String getNotes() { return notes; }
    public String getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
}
