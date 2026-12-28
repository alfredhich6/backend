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
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Column(name = "table_id") private UUID tableId;
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CafeOrderItem> items = new ArrayList<>();

    protected CafeOrder() {}

    public CafeOrder(String type, String customer, BigDecimal total) {
        this.publicId = UUID.randomUUID();
        this.status = OrderStatus.RECEIVED.name();
        this.orderType = type;
        this.customerName = customer;
        this.total = total;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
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
    }

    public UUID getPublicId() { return publicId; }
    public String getStatus() { return status; }
    public String getOrderType() { return orderType; }
    public String getCustomerName() { return customerName; }
    public BigDecimal getTotal() { return total; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public UUID getTableId() { return tableId; }
    public List<CafeOrderItem> getItems() { return items; }
}
