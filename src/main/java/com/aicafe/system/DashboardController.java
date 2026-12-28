package com.aicafe.system;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.OrderStatus;
import com.aicafe.tables.CafeTable;
import com.aicafe.tables.CafeTableRepository;
import com.aicafe.tables.CafeTableStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff/dashboard")
public class DashboardController {
    private final CafeOrderRepository orders;
    private final CafeTableRepository tables;

    public DashboardController(CafeOrderRepository orders, CafeTableRepository tables) {
        this.orders = orders;
        this.tables = tables;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public DashboardResponse dashboard() {
        Instant now = Instant.now();
        Instant dayStart = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant dayEnd = dayStart.plusSeconds(86400);
        Map<String, Long> orderCounts = new java.util.LinkedHashMap<>();
        for (OrderStatus status : OrderStatus.values()) orderCounts.put(status.name(), orders.countByStatus(status.name()));
        long ordersToday = orders.countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(dayStart, dayEnd);
        BigDecimal completedSalesToday = orders.completedSalesBetween(dayStart, dayEnd);
        Map<String, Long> tableCounts = new java.util.LinkedHashMap<>();
        for (CafeTableStatus status : CafeTableStatus.values()) tableCounts.put(status.name(), tables.countByStatus(status));
        int totalSeats = 0;
        int occupiedSeats = 0;
        for (CafeTableStatus status : CafeTableStatus.values()) {
            int seats = tables.seatsByStatus(status);
            totalSeats += seats;
            if (status == CafeTableStatus.OCCUPIED) occupiedSeats = seats;
        }
        long activeOrders = orderCounts.getOrDefault(OrderStatus.RECEIVED.name(), 0L)
            + orderCounts.getOrDefault(OrderStatus.ACCEPTED.name(), 0L)
            + orderCounts.getOrDefault(OrderStatus.PREPARING.name(), 0L)
            + orderCounts.getOrDefault(OrderStatus.READY.name(), 0L);
        List<RecentOrder> recent = orders.findTop6ByOrderByCreatedAtDesc().stream()
            .map(order -> new RecentOrder(order.getPublicId().toString(), order.getStatus(),
                order.getOrderType(), order.getCustomerName(), order.getTotal(), order.getCreatedAt()))
            .toList();
        return new DashboardResponse(now, ordersToday, completedSalesToday,
            activeOrders, orders.count(), orderCounts, tableCounts, tables.count(),
            totalSeats, occupiedSeats, recent);
    }

    public record DashboardResponse(Instant generatedAt, long ordersToday,
        BigDecimal completedSalesToday, long activeOrders, long allTimeOrders,
        Map<String, Long> ordersByStatus, Map<String, Long> tablesByStatus,
        long totalTables, int totalSeats, int occupiedSeats, List<RecentOrder> recentOrders) {}
    public record RecentOrder(String id, String status, String orderType,
        String customerName, BigDecimal total, Instant createdAt) {}
}
