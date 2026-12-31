package com.aicafe.finance;

import com.aicafe.inventory.InventoryCostingSettings;
import com.aicafe.inventory.InventoryCostingSettingsRepository;
import com.aicafe.inventory.InventoryCurrencyChangeEvent;
import com.aicafe.inventory.InventoryCurrencyChangeEventRepository;
import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.OrderRefund;
import com.aicafe.orders.OrderRefundRepository;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProfitabilityReportingService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final int MAX_DAYS = 366;
    private static final int MAX_ORDERS = 5000;

    private final CafeOrderRepository orders;
    private final OrderRefundRepository refunds;
    private final InventoryCostingSettingsRepository costingSettings;
    private final InventoryCurrencyChangeEventRepository currencyChanges;

    public ProfitabilityReportingService(CafeOrderRepository orders, OrderRefundRepository refunds,
            InventoryCostingSettingsRepository costingSettings,
            InventoryCurrencyChangeEventRepository currencyChanges) {
        this.orders = orders;
        this.refunds = refunds;
        this.costingSettings = costingSettings;
        this.currencyChanges = currencyChanges;
    }

    @Transactional(readOnly = true)
    public ProfitabilityReport report(LocalDate fromDate, LocalDate toDate, String timeZoneValue) {
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid inclusive date range is required");
        if (ChronoUnit.DAYS.between(fromDate, toDate) + 1 > MAX_DAYS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The reporting range cannot exceed 366 days");

        ZoneId zone = zone(timeZoneValue);
        Instant start = fromDate.atStartOfDay(zone).toInstant();
        Instant end = toDate.plusDays(1).atStartOfDay(zone).toInstant();
        Page<CafeOrder> page = orders.findAllByStatusAndUpdatedAtGreaterThanEqualAndUpdatedAtLessThan(
            "COMPLETED", start, end,
            PageRequest.of(0, MAX_ORDERS + 1, Sort.by(Sort.Direction.ASC, "updatedAt")));
        if (page.getTotalElements() > MAX_ORDERS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This range contains more than 5,000 completed orders. Narrow the date range to keep the report complete.");

        List<InventoryCurrencyChangeEvent> events = currencyChanges.findAllByOrderByEffectiveAtAsc();
        String currentCurrency = costingSettings.findById(1)
            .map(InventoryCostingSettings::getBaseCurrency).orElse(null);
        CurrencyTimeline timeline = new CurrencyTimeline(events, currentCurrency);
        Map<String, MutableProfit> byCurrency = new TreeMap<>();

        for (CafeOrder order : page.getContent()) {
            String salesCurrency = order.getSalesCurrency() == null
                ? timeline.currencyAt(order.getCreatedAt()) : order.getSalesCurrency();
            MutableProfit row = byCurrency.computeIfAbsent(key(salesCurrency), ignored -> new MutableProfit(salesCurrency));
            row.completedOrderCount++;
            row.grossSubtotal = row.grossSubtotal.add(amount(order.getSubtotal()));
            row.discountTotal = row.discountTotal.add(amount(order.getDiscountTotal()));
            row.currencyHistoryComplete &= timeline.complete;
            if (order.isTaxConfigured()) {
                row.taxAssessedOrderCount++;
                row.netSalesBeforeRefunds = row.netSalesBeforeRefunds.add(
                    amount(order.getTotal()).subtract(amount(order.getTaxAmount())));
            } else {
                row.taxNotAssessedOrderCount++;
            }

            String status = order.getInventoryCostingStatus() == null ? "NOT_ASSESSED" : order.getInventoryCostingStatus();
            BigDecimal cogs = order.getInventoryCogsAmount();
            String cogsCurrency = order.getInventoryCogsCurrency();
            if ("POSTED".equals(status) && (cogs == null || cogsCurrency == null)) status = "PENDING";
            if ("POSTED".equals(status)) row.fullyCostedOrderCount++;
            else if ("PARTIALLY_COSTED".equals(status)) row.partiallyCostedOrderCount++;
            else if ("PENDING".equals(status)) row.pendingCostingOrderCount++;
            else row.notAssessedCostingOrderCount++;

            if (("POSTED".equals(status) || "PARTIALLY_COSTED".equals(status)) && cogs != null && cogsCurrency != null) {
                row.recordedCogsByCurrency.merge(cogsCurrency, cogs, BigDecimal::add);
                if (!salesCurrency.equals(cogsCurrency)) row.cogsCurrencyMismatchOrderCount++;
            }
        }

        for (OrderRefund refund : refunds.findAllByRecordedAtGreaterThanEqualAndRecordedAtLessThanOrderByRecordedAtAsc(start, end)) {
            String salesCurrency = refund.getOrderSalesCurrency() == null
                ? timeline.currencyAt(refund.getOrderCreatedAt()) : refund.getOrderSalesCurrency();
            MutableProfit row = byCurrency.computeIfAbsent(key(salesCurrency), ignored -> new MutableProfit(salesCurrency));
            row.refundCount++;
            row.currencyHistoryComplete &= timeline.complete;
            if (refund.isOrderTaxConfigured()) {
                BigDecimal refundSales = amount(refund.getAmount())
                    .subtract(amount(refund.getTaxAmount())).subtract(amount(refund.getTipAmount()));
                row.refundedSales = row.refundedSales.add(refundSales);
            } else {
                row.refundTaxNotAssessedCount++;
            }
        }

        List<CurrencyProfitability> results = new ArrayList<>();
        for (MutableProfit row : byCurrency.values()) results.add(row.toRecord());
        return new ProfitabilityReport(fromDate, toDate, zone.getId(), results,
            "Ingredient contribution is net sales after discounts and recorded refunds, less fully posted ingredient COGS. It is not net profit; operating expenses, labour, rent and other overheads are not deducted.",
            "Refunds are attributed to the currency of the original order and included by refund-recorded date. COGS is never converted using an inferred exchange rate.");
    }

    private String key(String currency) { return currency == null ? "UNKNOWN" : currency; }
    private BigDecimal amount(BigDecimal value) { return value == null ? ZERO : value; }

    private ZoneId zone(String value) {
        try {
            if (value == null || !ZoneId.getAvailableZoneIds().contains(value)) throw new DateTimeException("Unknown time zone");
            return ZoneId.of(value);
        } catch (DateTimeException | NullPointerException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid IANA time zone is required");
        }
    }

    private static final class CurrencyTimeline {
        private final List<InventoryCurrencyChangeEvent> events;
        private final String initialCurrency;
        private final boolean complete;

        private CurrencyTimeline(List<InventoryCurrencyChangeEvent> events, String currentCurrency) {
            this.events = events.stream().sorted(Comparator.comparing(InventoryCurrencyChangeEvent::getEffectiveAt)).toList();
            this.initialCurrency = this.events.isEmpty() ? currentCurrency : this.events.get(0).getFromCurrency();
            boolean valid = initialCurrency != null;
            String expected = initialCurrency;
            for (InventoryCurrencyChangeEvent event : this.events) {
                if (!expected.equals(event.getFromCurrency())) valid = false;
                expected = event.getToCurrency();
            }
            if (currentCurrency != null && !expected.equals(currentCurrency)) valid = false;
            this.complete = valid;
        }

        private String currencyAt(Instant instant) {
            if (instant == null || initialCurrency == null) return null;
            String currency = initialCurrency;
            for (InventoryCurrencyChangeEvent event : events) {
                if (event.getEffectiveAt().isAfter(instant)) break;
                currency = event.getToCurrency();
            }
            return currency;
        }
    }

    private static final class MutableProfit {
        private final String currency;
        private int completedOrderCount;
        private int taxAssessedOrderCount;
        private int taxNotAssessedOrderCount;
        private int fullyCostedOrderCount;
        private int partiallyCostedOrderCount;
        private int pendingCostingOrderCount;
        private int notAssessedCostingOrderCount;
        private int cogsCurrencyMismatchOrderCount;
        private int refundCount;
        private int refundTaxNotAssessedCount;
        private boolean currencyHistoryComplete = true;
        private BigDecimal grossSubtotal = ZERO;
        private BigDecimal discountTotal = ZERO;
        private BigDecimal netSalesBeforeRefunds = ZERO;
        private BigDecimal refundedSales = ZERO;
        private final Map<String, BigDecimal> recordedCogsByCurrency = new TreeMap<>();

        private MutableProfit(String currency) { this.currency = currency; }

        private CurrencyProfitability toRecord() {
            boolean salesAssessed = taxNotAssessedOrderCount == 0 && refundTaxNotAssessedCount == 0;
            BigDecimal netSalesBeforeRefundsDisplay = taxNotAssessedOrderCount == 0 ? netSalesBeforeRefunds : null;
            BigDecimal netSales = salesAssessed ? netSalesBeforeRefunds.subtract(refundedSales) : null;
            BigDecimal refundsSalesDisplay = refundTaxNotAssessedCount == 0 ? refundedSales : null;
            BigDecimal sameCurrencyCogs = recordedCogsByCurrency.get(currency);
            BigDecimal coverage = completedOrderCount == 0 ? ZERO
                : BigDecimal.valueOf(fullyCostedOrderCount).multiply(new BigDecimal("100"))
                    .divide(BigDecimal.valueOf(completedOrderCount), 2, RoundingMode.HALF_UP);
            boolean allCosted = completedOrderCount > 0 && fullyCostedOrderCount == completedOrderCount;
            boolean cogsCurrencySafe = cogsCurrencyMismatchOrderCount == 0
                && (currency == null ? recordedCogsByCurrency.isEmpty()
                    : recordedCogsByCurrency.keySet().stream().allMatch(currency::equals));
            boolean contributionReady = salesAssessed && allCosted && cogsCurrencySafe && currencyHistoryComplete
                && currency != null && sameCurrencyCogs != null;
            BigDecimal contribution = contributionReady ? netSales.subtract(sameCurrencyCogs) : null;
            String status;
            if (!currencyHistoryComplete || currency == null) status = "CURRENCY_HISTORY_INCOMPLETE";
            else if (taxNotAssessedOrderCount > 0 || refundTaxNotAssessedCount > 0) status = "TAX_NOT_ASSESSED";
            else if (completedOrderCount == 0) status = "REFUNDS_ONLY";
            else if (!cogsCurrencySafe) status = "COGS_CURRENCY_MISMATCH";
            else if (!allCosted) status = "COGS_INCOMPLETE";
            else status = "READY";
            List<CurrencyAmount> cogs = recordedCogsByCurrency.entrySet().stream()
                .map(e -> new CurrencyAmount(e.getKey(), e.getValue())).toList();
            return new CurrencyProfitability(currency, completedOrderCount, grossSubtotal, discountTotal,
                taxAssessedOrderCount, taxNotAssessedOrderCount, netSalesBeforeRefundsDisplay, refundCount, refundsSalesDisplay,
                refundTaxNotAssessedCount, netSales == null ? null : netSales, fullyCostedOrderCount, partiallyCostedOrderCount,
                pendingCostingOrderCount, notAssessedCostingOrderCount, coverage, cogs,
                cogsCurrencyMismatchOrderCount, contribution, status);
        }
    }

    public record ProfitabilityReport(LocalDate fromDate, LocalDate toDate, String timeZone,
        List<CurrencyProfitability> currencies, String contributionDefinition, String reportingNotes) {}
    public record CurrencyProfitability(String currency, int completedOrderCount, BigDecimal grossSubtotal,
        BigDecimal discountTotal, int taxAssessedOrderCount, int taxNotAssessedOrderCount,
        BigDecimal netSalesBeforeRefunds, int refundCount, BigDecimal refundedSales,
        int refundTaxNotAssessedCount, BigDecimal netSalesAfterRefunds, int fullyCostedOrderCount, int partiallyCostedOrderCount,
        int pendingCostingOrderCount, int notAssessedCostingOrderCount, BigDecimal fullyCostedOrderCoveragePercent,
        List<CurrencyAmount> recordedCogsByCurrency, int cogsCurrencyMismatchOrderCount,
        BigDecimal ingredientContribution, String status) {}
    public record CurrencyAmount(String currency, BigDecimal amount) {}
}
