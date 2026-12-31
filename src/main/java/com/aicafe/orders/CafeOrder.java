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
    @Column(name = "discount_amount", nullable = false, precision = 10, scale = 2) private BigDecimal discountAmount = BigDecimal.ZERO;
    @Column(name = "discount_type", length = 20) private String discountType;
    @Column(name = "discount_value", precision = 12, scale = 4) private BigDecimal discountValue;
    @Column(name = "discount_reason", length = 500) private String discountReason;
    @Column(name = "discount_applied_at") private Instant discountAppliedAt;
    @Column(name = "discount_applied_by", length = 32) private String discountAppliedBy;
    @Column(name = "refunded_amount", nullable = false, precision = 10, scale = 2) private BigDecimal refundedAmount = BigDecimal.ZERO;
    @Column(name = "refund_status", nullable = false, length = 20) private String refundStatus = "NONE";
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Column(name = "completed_at") private Instant completedAt;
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
        this.total = total.setScale(2, java.math.RoundingMode.HALF_UP);
        this.subtotal = this.total;
        this.discountAmount = BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP);
        this.refundedAmount = BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP);
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        this.paymentStatus = "UNPAID";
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

    public void transitionTo(OrderStatus next) {
        OrderStatus current = OrderStatus.valueOf(status);
        if (!current.canTransitionTo(next)) {
            throw new IllegalStateException("Order cannot move from " + current + " to " + next);
        }
        status = next.name();
        updatedAt = Instant.now();
        if (next == OrderStatus.COMPLETED && completedAt == null) completedAt = updatedAt;
    }

    public void applyDiscount(DiscountType type, BigDecimal value, String reason, String actor) {
        if (OrderStatus.COMPLETED.name().equals(status) || OrderStatus.CANCELLED.name().equals(status))
            throw new IllegalStateException("Discounts can only be applied to active orders");
        if (!"UNPAID".equals(paymentStatus) || paidAmount != null)
            throw new IllegalStateException("A discount cannot be applied after payment has been recorded");
        if (discountType != null)
            throw new IllegalStateException("An order can have only one recorded discount");
        if (type == null || value == null || value.signum() <= 0)
            throw new IllegalArgumentException("Choose a positive discount value");
        if (reason == null || reason.isBlank())
            throw new IllegalArgumentException("A reason is required for the discount");
        BigDecimal calculated;
        if (type == DiscountType.PERCENTAGE) {
            if (value.compareTo(new BigDecimal("100")) > 0)
                throw new IllegalArgumentException("Percentage discount cannot exceed 100%");
            calculated = subtotal.multiply(value).divide(new BigDecimal("100"), 2, java.math.RoundingMode.HALF_UP);
        } else {
            calculated = value.setScale(2, java.math.RoundingMode.HALF_UP);
        }
        if (calculated.signum() <= 0 || calculated.compareTo(subtotal) > 0)
            throw new IllegalArgumentException("Discount must be at least one cent and cannot exceed the order subtotal");
        this.discountType = type.name();
        this.discountValue = value.setScale(type == DiscountType.PERCENTAGE ? 4 : 2, java.math.RoundingMode.HALF_UP);
        this.discountAmount = calculated;
        this.total = subtotal.subtract(calculated).setScale(2, java.math.RoundingMode.HALF_UP);
        this.discountReason = reason.trim().substring(0, Math.min(500, reason.trim().length()));
        this.discountAppliedAt = Instant.now();
        this.discountAppliedBy = actor;
        this.updatedAt = discountAppliedAt;
    }

    public void recordRefund(BigDecimal amount, BigDecimal cumulativeRefunded) {
        if (!OrderStatus.COMPLETED.name().equals(status))
            throw new IllegalStateException("Only completed orders can be refunded");
        if (!"PAID".equals(paymentStatus) || "REFUNDED".equals(refundStatus))
            throw new IllegalStateException("Only orders with recorded payment can be refunded");
        if (amount == null || amount.signum() <= 0 || paidAmount == null
                || cumulativeRefunded.compareTo(paidAmount) > 0)
            throw new IllegalArgumentException("Refund amount exceeds the remaining amount paid for this order");
        this.refundedAmount = cumulativeRefunded.setScale(2, java.math.RoundingMode.HALF_UP);
        this.refundStatus = this.refundedAmount.compareTo(paidAmount) == 0 ? "REFUNDED" : "PARTIALLY_REFUNDED";
        this.updatedAt = Instant.now();
    }

    public void complete(PaymentMethod method, BigDecimal amount, boolean paid) {
        OrderStatus current = OrderStatus.valueOf(status);
        if (!current.canTransitionTo(OrderStatus.COMPLETED)) {
            throw new IllegalStateException("Order cannot move from " + current + " to COMPLETED");
        }

        if ("PAID".equals(paymentStatus)) {
            if (!paid) {
                throw new IllegalStateException("A recorded payment cannot be changed to unpaid");
            }
            if (method != null || amount != null) {
                throw new IllegalStateException("Payment has already been recorded for this order");
            }
        } else if (total.signum() == 0) {
            if (paid || method != null || amount != null)
                throw new IllegalArgumentException("A fully discounted order is comped and does not take a payment");
            paymentStatus = "COMPED";
            paidAmount = BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP);
            paidAt = Instant.now();
        } else if (paid) {
            if (method == null || amount == null) {
                throw new IllegalArgumentException("Payment method and amount received are required");
            }
            if (amount.signum() <= 0 || amount.compareTo(total) != 0) {
                throw new IllegalArgumentException("The amount received must equal the full order total");
            }
            paymentStatus = "PAID";
            paymentMethod = method.name();
            paidAmount = amount;
            paidAt = Instant.now();
        } else if (method != null || amount != null) {
            throw new IllegalArgumentException("An unpaid completion cannot include a tender method or amount");
        }

        status = OrderStatus.COMPLETED.name();
        if (completedAt == null) completedAt = Instant.now();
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
    public BigDecimal getDiscountAmount() { return discountAmount; }
    public String getDiscountType() { return discountType; }
    public BigDecimal getDiscountValue() { return discountValue; }
    public String getDiscountReason() { return discountReason; }
    public Instant getDiscountAppliedAt() { return discountAppliedAt; }
    public String getDiscountAppliedBy() { return discountAppliedBy; }
    public BigDecimal getRefundedAmount() { return refundedAmount; }
    public String getRefundStatus() { return refundStatus; }
    public BigDecimal getRemainingRefundableAmount() {
        return paidAmount == null ? BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP)
            : paidAmount.subtract(refundedAmount == null ? BigDecimal.ZERO : refundedAmount).max(BigDecimal.ZERO);
    }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getCompletedAt() { return completedAt; }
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
