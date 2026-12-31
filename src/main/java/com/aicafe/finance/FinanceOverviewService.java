package com.aicafe.finance;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.OrderRefund;
import com.aicafe.orders.OrderRefundRepository;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FinanceOverviewService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final int MAX_DAYS = 366;
    private static final int MAX_DETAIL_ROWS = 5000;

    private final CafeOrderRepository orders;
    private final OrderRefundRepository refunds;

    public FinanceOverviewService(CafeOrderRepository orders, OrderRefundRepository refunds) {
        this.orders = orders;
        this.refunds = refunds;
    }

    @Transactional(readOnly = true)
    public FinanceOverview overview(LocalDate fromDate, LocalDate toDate, String timeZoneValue) {
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid inclusive date range is required");
        }
        long days = ChronoUnit.DAYS.between(fromDate, toDate) + 1;
        if (days > MAX_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The reporting range cannot exceed 366 days");
        }
        ZoneId zone = zone(timeZoneValue);
        Instant start = fromDate.atStartOfDay(zone).toInstant();
        Instant end = toDate.plusDays(1).atStartOfDay(zone).toInstant();

        Page<CafeOrder> page = orders.findAllByStatusAndUpdatedAtGreaterThanEqualAndUpdatedAtLessThan(
            "COMPLETED", start, end,
            PageRequest.of(0, MAX_DETAIL_ROWS + 1, Sort.by(Sort.Direction.ASC, "updatedAt")));
        if (page.getTotalElements() > MAX_DETAIL_ROWS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This range contains more than 5,000 completed orders. Narrow the date range to keep the report complete.");
        }

        Map<LocalDate, MutableDay> daily = new TreeMap<>();
        for (LocalDate day = fromDate; !day.isAfter(toDate); day = day.plusDays(1)) {
            daily.put(day, new MutableDay(day));
        }

        BigDecimal gross = ZERO, grossSubtotal = ZERO, discountTotal = ZERO, cash = ZERO, card = ZERO, other = ZERO, unpaid = ZERO, taxCollected = ZERO, tipsCollected = ZERO;
        int taxAssessedOrderCount = 0, taxNotAssessedOrderCount = 0;
        int paidCount = 0, unpaidCount = 0;
        int cogsPostedCount = 0, cogsPartiallyCostedCount = 0, cogsPendingCount = 0, cogsNotAssessedCount = 0;
        Map<String, BigDecimal> cogsTotals = new TreeMap<>();
        Map<String, Integer> cogsCurrencyOrders = new TreeMap<>();
        Map<LocalDate, Map<String, MutableCogsDay>> dailyCogs = new TreeMap<>();
        List<OrderRow> rows = new ArrayList<>();
        for (CafeOrder order : page.getContent()) {
            LocalDate day = order.getUpdatedAt().atZone(zone).toLocalDate();
            MutableDay bucket = daily.get(day);
            if (bucket == null) continue;
            BigDecimal total = amount(order.getTotal());
            BigDecimal subtotal = amount(order.getSubtotal());
            BigDecimal orderDiscount = amount(order.getDiscountTotal());
            BigDecimal orderTax = amount(order.getTaxAmount());
            BigDecimal orderTip = amount(order.getTipAmount());
            if (order.isTaxConfigured()) {
                taxAssessedOrderCount++;
                bucket.taxAssessedOrderCount++;
                taxCollected = taxCollected.add(orderTax);
            } else {
                taxNotAssessedOrderCount++;
                bucket.taxNotAssessedOrderCount++;
            }
            tipsCollected = tipsCollected.add(orderTip);
            bucket.taxCollected = bucket.taxCollected.add(orderTax);
            bucket.tipsCollected = bucket.tipsCollected.add(orderTip);
            gross = gross.add(total);
            grossSubtotal = grossSubtotal.add(subtotal);
            discountTotal = discountTotal.add(orderDiscount);
            bucket.grossSubtotal = bucket.grossSubtotal.add(subtotal);
            bucket.discountTotal = bucket.discountTotal.add(orderDiscount);
            bucket.netSales = bucket.netSales.add(total.subtract(orderTax));
            bucket.completedOrderCount++;
            BigDecimal collected = ZERO;
            BigDecimal outstanding = ZERO;
            String paymentStatus = order.getPaymentStatus() == null ? "UNPAID" : order.getPaymentStatus();
            String method = order.getPaymentMethod();
            if ("PAID".equals(paymentStatus)) {
                paidCount++;
                bucket.paidOrderCount++;
                collected = amount(order.getPaidAmount());
                switch (method == null ? "" : method) {
                    case "CASH" -> { cash = cash.add(collected); bucket.cashCollected = bucket.cashCollected.add(collected); }
                    case "CARD" -> { card = card.add(collected); bucket.cardCollected = bucket.cardCollected.add(collected); }
                    case "OTHER" -> { other = other.add(collected); bucket.otherCollected = bucket.otherCollected.add(collected); }
                    default -> { }
                }
            } else {
                unpaidCount++;
                bucket.unpaidOrderCount++;
                outstanding = total;
                unpaid = unpaid.add(outstanding);
                bucket.unpaidBalance = bucket.unpaidBalance.add(outstanding);
            }
            bucket.grossSales = bucket.grossSales.add(total);
            String costingStatus = order.getInventoryCostingStatus() == null
                ? "NOT_ASSESSED" : order.getInventoryCostingStatus();
            BigDecimal cogsAmount = order.getInventoryCogsAmount();
            String cogsCurrency = order.getInventoryCogsCurrency();
            if ("POSTED".equals(costingStatus) && (cogsAmount == null || cogsCurrency == null)) {
                costingStatus = "PENDING";
            }
            if ("POSTED".equals(costingStatus) || "PARTIALLY_COSTED".equals(costingStatus)) {
                if ("POSTED".equals(costingStatus)) cogsPostedCount++;
                else cogsPartiallyCostedCount++;
                if (cogsAmount != null && cogsCurrency != null) {
                    cogsTotals.merge(cogsCurrency, cogsAmount, BigDecimal::add);
                    cogsCurrencyOrders.merge(cogsCurrency, 1, Integer::sum);
                    LocalDate businessDay = day;
                    dailyCogs.computeIfAbsent(businessDay, ignored -> new TreeMap<>())
                        .computeIfAbsent(cogsCurrency, ignored -> new MutableCogsDay(businessDay, cogsCurrency))
                        .add(cogsAmount);
                }
            } else if ("PENDING".equals(costingStatus)) {
                cogsPendingCount++;
            } else {
                cogsNotAssessedCount++;
            }
            rows.add(new OrderRow(order.getPublicId(), day, order.getUpdatedAt(), order.getOrderType(),
                subtotal, orderDiscount, total, order.isTaxConfigured(), orderTax, orderTip, paymentStatus, method, collected, outstanding, costingStatus,
                cogsAmount, cogsCurrency, order.getInventoryCostingNote()));
        }

        List<RefundRow> refundRows = new ArrayList<>();
        BigDecimal refundTotal = ZERO, taxRefundTotal = ZERO, tipRefundTotal = ZERO;
        for (OrderRefund refund : refunds.findAllByRecordedAtGreaterThanEqualAndRecordedAtLessThanOrderByRecordedAtAsc(start, end)) {
            LocalDate refundDay = refund.getRecordedAt().atZone(zone).toLocalDate();
            BigDecimal refundAmount = amount(refund.getAmount());
            refundTotal = refundTotal.add(refundAmount);
            BigDecimal refundTax = amount(refund.getTaxAmount());
            BigDecimal refundTip = amount(refund.getTipAmount());
            taxRefundTotal = taxRefundTotal.add(refundTax);
            tipRefundTotal = tipRefundTotal.add(refundTip);
            MutableDay bucket = daily.get(refundDay);
            if (bucket != null) {
                bucket.refundTotal = bucket.refundTotal.add(refundAmount);
                bucket.taxRefundTotal = bucket.taxRefundTotal.add(refundTax);
                bucket.tipRefundTotal = bucket.tipRefundTotal.add(refundTip);
            }
            refundRows.add(new RefundRow(refund.getOrderPublicId(), refundDay, refund.getAmount(), refundTax, refundTip, refund.getMethod(),
                refund.getReason(), refund.getRecordedBy(), refund.getRecordedAt()));
        }
        List<DailyRow> dailyRows = daily.values().stream().map(MutableDay::toRecord).toList();
        List<CogsCurrencyTotal> cogsByCurrency = cogsTotals.entrySet().stream()
            .map(entry -> new CogsCurrencyTotal(entry.getKey(), entry.getValue(),
                cogsCurrencyOrders.getOrDefault(entry.getKey(), 0))).toList();
        List<DailyCogsRow> dailyCogsRows = dailyCogs.values().stream()
            .flatMap(byCurrency -> byCurrency.values().stream())
            .map(MutableCogsDay::toRecord).toList();
        return new FinanceOverview(fromDate, toDate, zone.getId(), start, end, rows.size(),
            paidCount, unpaidCount, gross, cash, card, other, unpaid, dailyRows, rows,
            cogsPostedCount, cogsPartiallyCostedCount, cogsPendingCount, cogsNotAssessedCount, cogsByCurrency, dailyCogsRows,
            grossSubtotal, discountTotal,
            taxNotAssessedOrderCount == 0 ? gross.subtract(taxCollected) : null,
            refundTotal, refundRows, taxCollected, tipsCollected, taxRefundTotal, tipRefundTotal,
            taxAssessedOrderCount, taxNotAssessedOrderCount,
            rows.isEmpty() ? "NO_ACTIVITY" : taxNotAssessedOrderCount == 0 ? "ASSESSED"
                : taxAssessedOrderCount == 0 ? "NOT_CONFIGURED" : "PARTIAL");
    }

    private BigDecimal amount(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private ZoneId zone(String value) {
        try {
            if (value == null || !ZoneId.getAvailableZoneIds().contains(value)) {
                throw new DateTimeException("Unknown time zone");
            }
            return ZoneId.of(value);
        } catch (DateTimeException | NullPointerException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid IANA time zone is required");
        }
    }

    private static final class MutableCogsDay {
        private final LocalDate businessDate;
        private final String currency;
        private BigDecimal amount = ZERO;
        private int orderCount;
        private MutableCogsDay(LocalDate businessDate, String currency) {
            this.businessDate = businessDate;
            this.currency = currency;
        }
        private void add(BigDecimal value) {
            amount = amount.add(value);
            orderCount++;
        }
        private DailyCogsRow toRecord() { return new DailyCogsRow(businessDate, currency, amount, orderCount); }
    }

    private static final class MutableDay {
        private final LocalDate businessDate;
        private int completedOrderCount;
        private int paidOrderCount;
        private int unpaidOrderCount;
        private BigDecimal grossSales = ZERO;
        private BigDecimal grossSubtotal = ZERO;
        private BigDecimal discountTotal = ZERO;
        private BigDecimal netSales = ZERO;
        private BigDecimal refundTotal = ZERO;
        private int taxAssessedOrderCount;
        private int taxNotAssessedOrderCount;
        private BigDecimal taxCollected = ZERO;
        private BigDecimal tipsCollected = ZERO;
        private BigDecimal taxRefundTotal = ZERO;
        private BigDecimal tipRefundTotal = ZERO;
        private BigDecimal cashCollected = ZERO;
        private BigDecimal cardCollected = ZERO;
        private BigDecimal otherCollected = ZERO;
        private BigDecimal unpaidBalance = ZERO;

        private MutableDay(LocalDate businessDate) { this.businessDate = businessDate; }

        private DailyRow toRecord() {
            return new DailyRow(businessDate, completedOrderCount, paidOrderCount, unpaidOrderCount,
                grossSales, cashCollected, cardCollected, otherCollected, unpaidBalance,
                grossSubtotal, discountTotal, taxNotAssessedOrderCount == 0 ? netSales : null, refundTotal,
                taxCollected, tipsCollected, taxRefundTotal, tipRefundTotal, taxAssessedOrderCount, taxNotAssessedOrderCount);
        }
    }

    public record FinanceOverview(LocalDate fromDate, LocalDate toDate, String timeZone,
        Instant periodStart, Instant periodEnd, int completedOrderCount, int paidOrderCount,
        int unpaidOrderCount, BigDecimal grossSales, BigDecimal cashCollected,
        BigDecimal cardCollected, BigDecimal otherCollected, BigDecimal unpaidBalance,
        List<DailyRow> daily, List<OrderRow> orders, int cogsPostedOrderCount, int cogsPartiallyCostedOrderCount,
        int cogsPendingOrderCount, int cogsNotAssessedOrderCount, List<CogsCurrencyTotal> cogsTotalsByCurrency,
        List<DailyCogsRow> dailyCogs, BigDecimal grossSubtotal, BigDecimal discountTotal,
        BigDecimal netSales, BigDecimal refundTotal, List<RefundRow> refunds,
        BigDecimal taxCollected, BigDecimal tipsCollected, BigDecimal taxRefundTotal, BigDecimal tipRefundTotal,
        int taxAssessedOrderCount, int taxNotAssessedOrderCount, String taxAssessmentStatus) {}

    public record DailyRow(LocalDate businessDate, int completedOrderCount, int paidOrderCount,
        int unpaidOrderCount, BigDecimal grossSales, BigDecimal cashCollected,
        BigDecimal cardCollected, BigDecimal otherCollected, BigDecimal unpaidBalance,
        BigDecimal grossSubtotal, BigDecimal discountTotal, BigDecimal netSales, BigDecimal refundTotal,
        BigDecimal taxCollected, BigDecimal tipsCollected, BigDecimal taxRefundTotal, BigDecimal tipRefundTotal,
        int taxAssessedOrderCount, int taxNotAssessedOrderCount) {}

    public record OrderRow(UUID publicId, LocalDate businessDate, Instant completedAt, String orderType,
        BigDecimal subtotal, BigDecimal discountTotal, BigDecimal total, boolean taxConfigured, BigDecimal taxAmount, BigDecimal tipAmount,
        String paymentStatus, String paymentMethod, BigDecimal collectedAmount, BigDecimal unpaidBalance,
        String inventoryCostingStatus, BigDecimal ingredientCogsAmount, String ingredientCogsCurrency,
        String inventoryCostingNote) {}
    public record RefundRow(UUID orderPublicId, LocalDate businessDate, BigDecimal amount, BigDecimal taxAmount, BigDecimal tipAmount, String method,
        String reason, String recordedBy, Instant recordedAt) {}
    public record CogsCurrencyTotal(String currency, BigDecimal amount, int orderCount) {}
    public record DailyCogsRow(LocalDate businessDate, String currency, BigDecimal amount, int orderCount) {}
}
