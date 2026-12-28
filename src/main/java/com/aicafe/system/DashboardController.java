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
import java.util.EnumMap;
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
        List<CafeOrder> allOrders = orders.findAllByOrderByCreatedAtAsc();
        List<CafeTable> allTables = tables.findAllByOrderByLabelAsc();

        Map<String, Long> orderCounts = new java.util.LinkedHashMap<>();
        for (OrderStatus status : OrderStatus.values()) {
            orderCounts.put(status.name(), allOrders.stream()
                .filter(order -> status.name().equals(order.getStatus())).count());
        }
        List<CafeOrder> todayOrders = allOrders.stream()
            .filter(order -> !order.getCreatedAt().isBefore(dayStart) && order.getCreatedAt().isBefore(now))
            .toList();
        BigDecimal completedSalesToday = todayOrders.stream()
            .filter(order -> OrderStatus.COMPLETED.name().equals(order.getStatus()))
            .map(CafeOrder::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<String, Long> tableCounts = new java.util.LinkedHashMap<>();
        for (CafeTableStatus status : CafeTableStatus.values()) {
            tableCounts.put(status.name(), allTables.stream()
                .filter(table -> table.getStatus() == status).count());
        }
        int totalSeats = allTables.stream().mapToInt(CafeTable::getSeats).sum();
        int occupiedSeats = allTables.stream().filter(table -> table.getStatus() == CafeTableStatus.OCCUPIED)
            .mapToInt(CafeTable::getSeats).sum();

        List<RecentOrder> recent = allOrders.stream().sorted((a, b) ->
            b.getCreatedAt().compareTo(a.getCreatedAt())).limit(6)
            .map(order -> new RecentOrder(order.getPublicId().toString(), order.getStatus(),
                order.getOrderType(), order.getCustomerName(), order.getTotal(), order.getCreatedAt()))
            .toList();

        long activeOrders = allOrders.stream().filter(order ->
            order.getStatus().equals(OrderStatus.RECEIVED.name())
                || order.getStatus().equals(OrderStatus.ACCEPTED.name())
                || order.getStatus().equals(OrderStatus.PREPARING.name())
                || order.getStatus().equals(OrderStatus.READY.name())).count();

        return new DashboardResponse(now, todayOrders.size(), completedSalesToday,
            activeOrders, allOrders.size(), orderCounts, tableCounts, allTables.size(),
            totalSeats, occupiedSeats, recent);
    }

    public record DashboardResponse(Instant generatedAt, long ordersToday,
        BigDecimal completedSalesToday, long activeOrders, long allTimeOrders,
        Map<String, Long> ordersByStatus, Map<String, Long> tablesByStatus,
        long totalTables, int totalSeats, int occupiedSeats, List<RecentOrder> recentOrders) {}
    public record RecentOrder(String id, String status, String orderType,
        String customerName, BigDecimal total, Instant createdAt) {}
}
