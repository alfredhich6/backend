package com.aicafe.finance;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderItem;
import com.aicafe.orders.CafeOrderRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SalesAnalyticsService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final List<String> ORDER_TYPES = List.of("DINE_IN", "TAKEAWAY");
    private static final List<String> PAYMENT_STATUSES = List.of("PAID", "UNPAID");
    private static final List<String> TENDER_METHODS = List.of("CASH", "CARD", "OTHER");
    private final CafeOrderRepository orders;

    public SalesAnalyticsService(CafeOrderRepository orders) {
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public AnalyticsResponse report(LocalDate from, LocalDate to, String timeZone,
            String orderType, String paymentStatus, String tenderMethod,
            boolean comparePrevious, int page, int size) {
        ZoneId zone = validate(from, to, timeZone, orderType, paymentStatus, tenderMethod, page, size);
        List<CafeOrder> currentOrders = filteredOrders(from, to, zone, orderType, paymentStatus, tenderMethod);
        Metrics metrics = metrics(currentOrders);
        Metrics previousMetrics = null;
        BigDecimal grossSalesChange = null;
        BigDecimal grossSalesChangePercent = null;
        Integer orderCountChange = null;
        if (comparePrevious) {
            long days = ChronoUnit.DAYS.between(from, to) + 1;
            LocalDate previousTo = from.minusDays(1);
            LocalDate previousFrom = previousTo.minusDays(days - 1);
            List<CafeOrder> previousOrders = filteredOrders(previousFrom, previousTo, zone,
                orderType, paymentStatus, tenderMethod);
            previousMetrics = metrics(previousOrders);
            grossSalesChange = metrics.grossSales().subtract(previousMetrics.grossSales());
            if (previousMetrics.grossSales().signum() != 0) {
                grossSalesChangePercent = grossSalesChange.multiply(new BigDecimal("100"))
                    .divide(previousMetrics.grossSales(), 2, RoundingMode.HALF_UP);
            }
            orderCountChange = metrics.completedOrderCount() - previousMetrics.completedOrderCount();
        }

        long total = currentOrders.size();
        int fromIndex = (int) Math.min((long) page * size, total);
        int toIndex = (int) Math.min((long) fromIndex + size, total);
        List<OrderRow> rows = currentOrders.subList(fromIndex, toIndex).stream().map(this::row).toList();
        int totalPages = (int) ((total + size - 1) / size);
        return new AnalyticsResponse(from, to, zone.getId(), Instant.now(), orderType, paymentStatus,
            tenderMethod, comparePrevious, metrics, previousMetrics, grossSalesChange,
            grossSalesChangePercent, orderCountChange, trend(from, to, zone, currentOrders),
            channelBreakdown(currentOrders), tenderBreakdown(currentOrders), page, size,
            total, totalPages, rows);
    }

    @Transactional(readOnly = true)
    public String exportCsv(LocalDate from, LocalDate to, String timeZone,
            String orderType, String paymentStatus, String tenderMethod) {
        ZoneId zone = validate(from, to, timeZone, orderType, paymentStatus, tenderMethod, 0, 25);
        List<CafeOrder> filtered = filteredOrders(from, to, zone, orderType, paymentStatus, tenderMethod);
        Instant generatedAt = Instant.now();
        StringBuilder csv = new StringBuilder();
        csv.append("# generated_at,").append(generatedAt).append("\r\n");
        csv.append("# time_zone,").append(csv(zone.getId())).append("\r\n");
        csv.append("# from,").append(from).append("\r\n");
        csv.append("# to,").append(to).append("\r\n");
        csv.append("# order_type,").append(csv(orderType)).append("\r\n");
        csv.append("# payment_status,").append(csv(paymentStatus)).append("\r\n");
        csv.append("# tender_method,").append(csv(tenderMethod)).append("\r\n");
        csv.append("order_id,completed_at,order_type,total,payment_status,payment_method,paid_amount,unpaid_balance\r\n");
        for (CafeOrder order : filtered) {
            BigDecimal unpaidBalance = "UNPAID".equals(order.getPaymentStatus()) ? order.getTotal() : ZERO;
            csv.append(order.getPublicId()).append(',')
                .append(order.getUpdatedAt()).append(',')
                .append(csv(order.getOrderType())).append(',')
                .append(order.getTotal().toPlainString()).append(',')
                .append(csv(order.getPaymentStatus())).append(',')
                .append(csv(order.getPaymentMethod())).append(',')
                .append(order.getPaidAmount() == null ? "" : order.getPaidAmount().toPlainString()).append(',')
                .append(unpaidBalance.toPlainString()).append("\r\n");
        }
        return csv.toString();
    }

    private List<CafeOrder> filteredOrders(LocalDate from, LocalDate to, ZoneId zone,
            String orderType, String paymentStatus, String tenderMethod) {
        Instant start = from.atStartOfDay(zone).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(zone).toInstant();
        return orders.findAllByStatusAndUpdatedAtGreaterThanEqualAndUpdatedAtLessThan(
                "COMPLETED", start, end).stream()
            .filter(order -> orderType == null || orderType.equals(order.getOrderType()))
            .filter(order -> paymentStatus == null || paymentStatus.equals(order.getPaymentStatus()))
            .filter(order -> tenderMethod == null || tenderMethod.equals(order.getPaymentMethod()))
            .sorted(Comparator.comparing(CafeOrder::getUpdatedAt).reversed())
            .toList();
    }

    private Metrics metrics(List<CafeOrder> values) {
        BigDecimal gross = ZERO, cash = ZERO, card = ZERO, other = ZERO, unpaid = ZERO;
        int paidCount = 0, unpaidCount = 0;
        for (CafeOrder order : values) {
            gross = gross.add(order.getTotal());
            if ("PAID".equals(order.getPaymentStatus())) {
                paidCount++;
                BigDecimal amount = order.getPaidAmount() == null ? ZERO : order.getPaidAmount();
                switch (order.getPaymentMethod() == null ? "" : order.getPaymentMethod()) {
                    case "CASH" -> cash = cash.add(amount);
                    case "CARD" -> card = card.add(amount);
                    case "OTHER" -> other = other.add(amount);
                    default -> { }
                }
            } else {
                unpaidCount++;
                unpaid = unpaid.add(order.getTotal());
            }
        }
        BigDecimal average = values.isEmpty() ? null
            : gross.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
        return new Metrics(gross, values.size(), paidCount, unpaidCount, cash, card, other, unpaid, average);
    }

    private List<DailyPoint> trend(LocalDate from, LocalDate to, ZoneId zone, List<CafeOrder> values) {
        Map<LocalDate, DailyAccumulator> days = new TreeMap<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            days.put(day, new DailyAccumulator());
        }
        for (CafeOrder order : values) {
            LocalDate day = order.getUpdatedAt().atZone(zone).toLocalDate();
            DailyAccumulator accumulator = days.get(day);
            if (accumulator != null) {
                accumulator.sales = accumulator.sales.add(order.getTotal());
                accumulator.orders++;
            }
        }
        return days.entrySet().stream()
            .map(entry -> new DailyPoint(entry.getKey(), entry.getValue().sales, entry.getValue().orders))
            .toList();
    }

    private List<BreakdownPoint> channelBreakdown(List<CafeOrder> values) {
        Map<String, BreakdownAccumulator> totals = new LinkedHashMap<>();
        for (CafeOrder order : values) {
            BreakdownAccumulator accumulator = totals.computeIfAbsent(order.getOrderType(), key -> new BreakdownAccumulator());
            accumulator.amount = accumulator.amount.add(order.getTotal());
            accumulator.orders++;
        }
        return totals.entrySet().stream()
            .map(entry -> new BreakdownPoint(entry.getKey(), entry.getValue().amount, entry.getValue().orders))
            .toList();
    }

    private List<BreakdownPoint> tenderBreakdown(List<CafeOrder> values) {
        Map<String, BreakdownAccumulator> totals = new LinkedHashMap<>();
        for (CafeOrder order : values) {
            String label = "PAID".equals(order.getPaymentStatus())
                ? order.getPaymentMethod() : "UNPAID";
            if (label == null) label = "UNSPECIFIED";
            BreakdownAccumulator accumulator = totals.computeIfAbsent(label, key -> new BreakdownAccumulator());
            accumulator.amount = accumulator.amount.add("PAID".equals(order.getPaymentStatus())
                ? (order.getPaidAmount() == null ? ZERO : order.getPaidAmount()) : order.getTotal());
            accumulator.orders++;
        }
        return totals.entrySet().stream()
            .map(entry -> new BreakdownPoint(entry.getKey(), entry.getValue().amount, entry.getValue().orders))
            .toList();
    }

    private OrderRow row(CafeOrder order) {
        BigDecimal unpaid = "UNPAID".equals(order.getPaymentStatus()) ? order.getTotal() : ZERO;
        return new OrderRow(order.getPublicId(), order.getUpdatedAt(), order.getOrderType(),
            order.getTotal(), order.getPaymentStatus(), order.getPaymentMethod(),
            order.getPaidAmount(), unpaid);
    }

    private ZoneId validate(LocalDate from, LocalDate to, String timeZone,
            String orderType, String paymentStatus, String tenderMethod, int page, int size) {
        if (from == null || to == null || to.isBefore(from)
                || ChronoUnit.DAYS.between(from, to) > 365) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Choose a valid date range of no more than 366 days");
        }
        ZoneId zone;
        try {
            if (timeZone == null || !ZoneId.getAvailableZoneIds().contains(timeZone)) {
                throw new DateTimeException("Unknown time zone");
            }
            zone = ZoneId.of(timeZone);
        } catch (DateTimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid IANA time zone is required");
        }
        if (orderType != null && !ORDER_TYPES.contains(orderType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported order type filter");
        }
        if (paymentStatus != null && !PAYMENT_STATUSES.contains(paymentStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported payment status filter");
        }
        if (tenderMethod != null && !TENDER_METHODS.contains(tenderMethod)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported tender method filter");
        }
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be non-negative and size between 1 and 100");
        }
        return zone;
    }

    private String csv(String value) {
        if (value == null) return "";
        String escaped = value.replace("\"", "\"\"");
        return escaped.contains(",") || escaped.contains("\"") || escaped.contains("\r") || escaped.contains("\n")
            ? "\"" + escaped + "\"" : escaped;
    }

    private static class DailyAccumulator {
        private BigDecimal sales = ZERO;
        private int orders;
    }
    private static class BreakdownAccumulator {
        private BigDecimal amount = ZERO;
        private int orders;
    }

    public record Metrics(BigDecimal grossSales, int completedOrderCount, int paidOrderCount,
        int unpaidOrderCount, BigDecimal cashCollected, BigDecimal cardCollected,
        BigDecimal otherCollected, BigDecimal unpaidBalance, BigDecimal averageOrderValue) {}
    public record DailyPoint(LocalDate businessDate, BigDecimal grossSales, int orderCount) {}
    public record BreakdownPoint(String label, BigDecimal amount, int orderCount) {}
    public record OrderRow(java.util.UUID orderId, Instant completedAt, String orderType, BigDecimal total,
        String paymentStatus, String paymentMethod, BigDecimal paidAmount, BigDecimal unpaidBalance) {}
    public record AnalyticsResponse(LocalDate fromDate, LocalDate toDate, String timeZone, Instant generatedAt,
        String orderTypeFilter, String paymentStatusFilter, String tenderMethodFilter, boolean comparisonIncluded,
        Metrics metrics, Metrics previousPeriodMetrics, BigDecimal grossSalesChange,
        BigDecimal grossSalesChangePercent, Integer orderCountChange, List<DailyPoint> dailyTrend,
        List<BreakdownPoint> channelBreakdown, List<BreakdownPoint> tenderBreakdown,
        int page, int size, long totalElements, int totalPages, List<OrderRow> orders) {}
}
