package com.aicafe.orders;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "cafe_orders")
public class CafeOrder {
    @Id @GeneratedValue private UUID id;
    @Column(nullable = false, unique = true) private UUID publicId;
    @Column(nullable = false, length = 40) private String status;
    @Column(name = "order_type", nullable = false, length = 40) private String orderType;
    @Column(name = "customer_name", length = 100) private String customerName;
    @Column(nullable = false, precision = 10, scale = 2) private BigDecimal total;
    @Column(nullable = false, precision = 10, scale = 2) private BigDecimal subtotal;
    @Column(name = "discount_total", nullable = false, precision = 10, scale = 2) private BigDecimal discountTotal = BigDecimal.ZERO;
    @Column(name = "sales_currency", length = 3) private String salesCurrency;
    @Convert(converter = BooleanToIntegerConverter.class)
    @Column(name = "tax_configured", nullable = false)
    private Boolean taxConfigured = Boolean.FALSE;
    @Column(name = "tax_name", length = 80) private String taxName;
    @Column(name = "tax_rate", precision = 7, scale = 4) private BigDecimal taxRate;
    @Column(name = "tax_pricing_mode", length = 20) private String taxPricingMode;
    @Column(name = "tax_amount", nullable = false, precision = 10, scale = 2) private BigDecimal taxAmount = BigDecimal.ZERO;
    @Column(name = "tip_amount", nullable = false, precision = 10, scale = 2) private BigDecimal tipAmount = BigDecimal.ZERO;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Column(name = "table_id") private UUID tableId;
    @Column(name = "payment_status", nullable = false, length = 20) private String paymentStatus = "UNPAID";
    @Column(name = "payment_method", length = 20) private String paymentMethod;
    @Column(name = "paid_amount", precision = 10, scale = 2) private BigDecimal paidAmount;
    @Column(name = "paid_at") private Instant paidAt;
    @Column(name = "inventory_costing_status", nullable = false, length = 20) private String inventoryCostingStatus = "NOT_ASSESSED";
    @Column(name = "inventory_cogs_amount", precision = 24, scale = 9) private BigDecimal inventoryCogsAmount;
    @Column(name = "inventory_cogs_currency", length = 3) private String inventoryCogsCurrency;
    @Column(name = "inventory_costing_note", length = 500) private String inventoryCostingNote;
    @Column(name = "inventory_costing_retryable", nullable = false) private boolean inventoryCostingRetryable;
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CafeOrderItem> items = new ArrayList<>();

    protected CafeOrder() {}

    public CafeOrder(String type, String customer, BigDecimal total) {
        this.publicId = UUID.randomUUID();
        this.status = OrderStatus.RECEIVED.name();
        this.orderType = type;
        this.customerName = customer;
        this.total = total;
        this.subtotal = total;
        this.discountTotal = BigDecimal.ZERO;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        this.paymentStatus = "UNPAID";
    }

    public void snapshotSalesCurrency(String currency) {
        if (currency == null || !currency.matches("[A-Z]{3}"))
            throw new IllegalArgumentException("Sales currency must be a three-letter ISO code");
        if (salesCurrency != null && !salesCurrency.equals(currency))
            throw new IllegalStateException("Sales currency is immutable once recorded");
        salesCurrency = currency;
    }

    public void addItem(CafeOrderItem item) {
        items.add(item);
        item.setOrder(this);
    }

    public void assignToTable(UUID tableId) {
        if (!"DINE_IN".equals(orderType) || "COMPLETED".equals(status) || "CANCELLED".equals(status)) {
            throw new IllegalStateException("Only active dine-in orders can be assigned to a table");
        }
        this.tableId = tableId;
        this.updatedAt = Instant.now();
    }

    public void applyDiscount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.compareTo(subtotal.subtract(discountTotal)) > 0) {
            throw new IllegalArgumentException("Discount must be positive and cannot exceed the remaining order amount");
        }
        discountTotal = discountTotal.add(amount).setScale(2, java.math.RoundingMode.HALF_UP);
        recalculateFinancialTotals();
        updatedAt = Instant.now();
    }

    public void reverseDiscount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.compareTo(discountTotal) > 0) throw new IllegalArgumentException("Discount reversal exceeds the remaining order discount");
        discountTotal = discountTotal.subtract(amount).setScale(2, java.math.RoundingMode.HALF_UP);
        recalculateFinancialTotals();
        updatedAt = Instant.now();
    }

    public void transitionTo(OrderStatus next) {
        OrderStatus current = OrderStatus.valueOf(status);
        if (!current.canTransitionTo(next)) {
            throw new IllegalStateException("Order cannot move from " + current + " to " + next);
        }
        status = next.name();
        updatedAt = Instant.now();
    }

    public void configureTax(boolean configured, String name, BigDecimal rate, String pricingMode) {
        this.taxConfigured = configured;
        this.taxName = configured ? name : null;
        this.taxRate = configured ? rate.setScale(4, java.math.RoundingMode.HALF_UP) : null;
        this.taxPricingMode = configured ? pricingMode : null;
        recalculateFinancialTotals();
    }

    private void recalculateFinancialTotals() {
        BigDecimal discountedAmount = subtotal.subtract(discountTotal)
            .setScale(2, java.math.RoundingMode.HALF_UP);
        if (!taxConfigured || taxRate == null) {
            taxAmount = BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP);
            total = discountedAmount;
            return;
        }
        BigDecimal rate = taxRate;
        if ("INCLUSIVE".equals(taxPricingMode)) {
            taxAmount = discountedAmount.multiply(rate)
                .divide(new BigDecimal("100").add(rate), 2, java.math.RoundingMode.HALF_UP);
            total = discountedAmount;
        } else {
            taxAmount = discountedAmount.multiply(rate)
                .divide(new BigDecimal("100"), 2, java.math.RoundingMode.HALF_UP);
            total = discountedAmount.add(taxAmount).setScale(2, java.math.RoundingMode.HALF_UP);
        }
    }

    public void complete(PaymentMethod method, BigDecimal amount, boolean paid) {
        complete(method, amount, paid, BigDecimal.ZERO);
    }

    public void complete(PaymentMethod method, BigDecimal amount, boolean paid, BigDecimal tip) {
        OrderStatus current = OrderStatus.valueOf(status);
        if (!current.canTransitionTo(OrderStatus.COMPLETED)) {
            throw new IllegalStateException("Order cannot move from " + current + " to COMPLETED");
        }
        BigDecimal normalizedTip = tip == null ? BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP)
            : tip.setScale(2, java.math.RoundingMode.HALF_UP);
        if (normalizedTip.signum() < 0) throw new IllegalArgumentException("Tip cannot be negative");

        if ("PAID".equals(paymentStatus)) {
            if (!paid) throw new IllegalStateException("A recorded payment cannot be changed to unpaid");
            if (method != null || amount != null || normalizedTip.signum() != 0) {
                throw new IllegalStateException("Payment has already been recorded for this order");
            }
        } else if (paid) {
            if (method == null || amount == null) {
                throw new IllegalArgumentException("Payment method and amount received are required");
            }
            BigDecimal expected = total.add(normalizedTip).setScale(2, java.math.RoundingMode.HALF_UP);
            if (amount.signum() <= 0 || amount.setScale(2, java.math.RoundingMode.HALF_UP).compareTo(expected) != 0) {
                throw new IllegalArgumentException("The amount received must equal the order total plus tip");
            }
            paymentStatus = "PAID";
            paymentMethod = method.name();
            paidAmount = amount.setScale(2, java.math.RoundingMode.HALF_UP);
            tipAmount = normalizedTip;
            paidAt = Instant.now();
        } else if (method != null || amount != null || normalizedTip.signum() != 0) {
            throw new IllegalArgumentException("An unpaid completion cannot include a tender method, amount or tip");
        }

        status = OrderStatus.COMPLETED.name();
        updatedAt = Instant.now();
    }

    public void markInventoryCostingPending(String note, boolean retryable) {
        this.inventoryCostingStatus = "PENDING";
        this.inventoryCogsAmount = null;
        this.inventoryCogsCurrency = null;
        this.inventoryCostingNote = note == null || note.isBlank() ? "Inventory costing needs review" : note.trim();
        this.inventoryCostingRetryable = retryable;
    }
    public void markInventoryCostingPartiallyCosted(BigDecimal amount, String currency, String note) {
        this.inventoryCostingStatus = "PARTIALLY_COSTED";
        this.inventoryCogsAmount = amount == null ? null : amount.setScale(9, java.math.RoundingMode.HALF_UP);
        this.inventoryCogsCurrency = currency;
        this.inventoryCostingNote = note == null || note.isBlank()
            ? "Some recipe-based stock was issued, but the order is only partially costed."
            : note.trim().substring(0, Math.min(500, note.trim().length()));
        this.inventoryCostingRetryable = false;
    }
    public void markInventoryCostingNotAssessed(String note) {
        this.inventoryCostingStatus = "NOT_ASSESSED";
        this.inventoryCogsAmount = null;
        this.inventoryCogsCurrency = null;
        this.inventoryCostingNote = note == null || note.isBlank() ? null : note.trim();
        this.inventoryCostingRetryable = false;
    }
    public void markInventoryCostingPosted(BigDecimal amount, String currency) {
        this.inventoryCostingStatus = "POSTED";
        this.inventoryCogsAmount = amount.setScale(9, java.math.RoundingMode.HALF_UP);
        this.inventoryCogsCurrency = currency;
        this.inventoryCostingNote = null;
        this.inventoryCostingRetryable = false;
    }
    public UUID getId() { return id; }
    public UUID getPublicId() { return publicId; }
    public String getStatus() { return status; }
    public String getOrderType() { return orderType; }
    public String getCustomerName() { return customerName; }
    public BigDecimal getTotal() { return total; }
    public BigDecimal getSubtotal() { return subtotal; }
    public String getSalesCurrency() { return salesCurrency; }
    public BigDecimal getDiscountTotal() { return discountTotal; }
    public boolean isTaxConfigured() { return taxConfigured; }
    public String getTaxName() { return taxName; }
    public BigDecimal getTaxRate() { return taxRate; }
    public String getTaxPricingMode() { return taxPricingMode; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public BigDecimal getTipAmount() { return tipAmount; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public UUID getTableId() { return tableId; }
    public String getPaymentStatus() { return paymentStatus; }
    public String getPaymentMethod() { return paymentMethod; }
    public BigDecimal getPaidAmount() { return paidAmount; }
    public Instant getPaidAt() { return paidAt; }
    public List<CafeOrderItem> getItems() { return items; }
    public String getInventoryCostingStatus() { return inventoryCostingStatus; }
    public BigDecimal getInventoryCogsAmount() { return inventoryCogsAmount; }
    public String getInventoryCogsCurrency() { return inventoryCogsCurrency; }
    public String getInventoryCostingNote() { return inventoryCostingNote; }
    public boolean isInventoryCostingRetryable() { return inventoryCostingRetryable; }
}
