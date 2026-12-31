package com.aicafe.finance;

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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only expense reporting. Standalone expense bills remain separate from
 * Purchasing supplier invoices and from Inventory ingredient COGS.
 */
@Service
public class ExpenseReportingService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final int MAX_DAYS = 366;
    private static final int MAX_BILLS = 5000;
    private final ExpenseBillRepository bills;

    public ExpenseReportingService(ExpenseBillRepository bills) {
        this.bills = bills;
    }

    @Transactional(readOnly = true)
    public ExpenseReport report(LocalDate fromDate, LocalDate toDate, String timeZoneValue) {
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid inclusive date range is required");
        }
        if (ChronoUnit.DAYS.between(fromDate, toDate) + 1 > MAX_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The reporting range cannot exceed 366 days");
        }
        ZoneId zone = zone(timeZoneValue);
        Instant periodStart = fromDate.atStartOfDay(zone).toInstant();
        Instant periodEnd = toDate.plusDays(1).atStartOfDay(zone).toInstant();

        Page<ExpenseBill> page = bills.findAllByIncurredDateLessThanEqual(toDate,
            PageRequest.of(0, MAX_BILLS + 1, Sort.by(Sort.Direction.ASC, "incurredDate", "createdAt")));
        if (page.getTotalElements() > MAX_BILLS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This report requires more than 5,000 historical expense bills to calculate complete period-end balances. No partial totals are returned.");
        }

        Map<String, MutableCurrency> currencies = new TreeMap<>();
        Map<String, MutableCategory> categories = new TreeMap<>();
        LocalDate asOf = toDate;
        for (ExpenseBill bill : page.getContent()) {
            String currency = bill.getCurrency();
            MutableCurrency totals = null;
            boolean incurredInPeriod = !bill.getIncurredDate().isBefore(fromDate)
                && !bill.getIncurredDate().isAfter(toDate);
            if (incurredInPeriod) {
                totals = currencies.computeIfAbsent(currency, MutableCurrency::new);
                totals.billCount++;
                totals.netExpense = totals.netExpense.add(amount(bill.getNetAmount()));
                totals.taxAmount = totals.taxAmount.add(amount(bill.getTaxAmount()));
                totals.grossExpense = totals.grossExpense.add(amount(bill.getGrossAmount()));
                String categoryKey = currency + "|" + bill.getCategory();
                MutableCategory category = categories.computeIfAbsent(categoryKey,
                    ignored -> new MutableCategory(currency, bill.getCategory()));
                category.billCount++;
                category.netExpense = category.netExpense.add(amount(bill.getNetAmount()));
                category.taxAmount = category.taxAmount.add(amount(bill.getTaxAmount()));
                category.grossExpense = category.grossExpense.add(amount(bill.getGrossAmount()));
            }

            BigDecimal paidAsOf = ZERO;
            for (ExpensePayment payment : bill.getPayments()) {
                Instant paidAt = payment.getPaidAt();
                if (paidAt != null && paidAt.isBefore(periodEnd)) {
                    paidAsOf = paidAsOf.add(amount(payment.getAmount()));
                }
                if (paidAt != null && !paidAt.isBefore(periodStart) && paidAt.isBefore(periodEnd)) {
                    totals = currencies.computeIfAbsent(currency, MutableCurrency::new);
                    totals.paymentsRecordedInPeriod = totals.paymentsRecordedInPeriod.add(amount(payment.getAmount()));
                }
            }

            BigDecimal outstanding = amount(bill.getGrossAmount()).subtract(paidAsOf);
            if (outstanding.signum() <= 0) continue;
            totals = currencies.computeIfAbsent(currency, MutableCurrency::new);
            totals.outstandingBalance = totals.outstandingBalance.add(outstanding);
            if (bill.getDueDate() == null) {
                totals.noDueDate = totals.noDueDate.add(outstanding);
            } else {
                long daysOverdue = ChronoUnit.DAYS.between(bill.getDueDate(), asOf);
                if (daysOverdue <= 0) totals.current = totals.current.add(outstanding);
                else if (daysOverdue <= 30) totals.days1To30 = totals.days1To30.add(outstanding);
                else if (daysOverdue <= 60) totals.days31To60 = totals.days31To60.add(outstanding);
                else if (daysOverdue <= 90) totals.days61To90 = totals.days61To90.add(outstanding);
                else totals.over90Days = totals.over90Days.add(outstanding);
            }
        }

        List<CurrencyExpenseSummary> currencyRows = currencies.values().stream().map(MutableCurrency::record).toList();
        List<CategoryExpenseSummary> categoryRows = categories.values().stream().map(MutableCategory::record).toList();
        return new ExpenseReport(fromDate, toDate, zone.getId(), currencyRows, categoryRows,
            "Expense totals are grouped by currency. Expense amounts are grouped by incurred date; payments are grouped by payment-recorded timestamp; outstanding balances and aging are measured at the end of the selected period.",
            "This standalone expense register is not Purchasing accounts payable and is not ingredient COGS. Do not enter the same purchase-order supplier invoice here as a separate expense. No expense amount is subtracted from ingredient contribution, and this report is not net profit.");
    }

    private BigDecimal amount(BigDecimal value) { return value == null ? ZERO : value; }

    private ZoneId zone(String value) {
        try {
            if (value == null || !ZoneId.getAvailableZoneIds().contains(value)) throw new DateTimeException("Unknown time zone");
            return ZoneId.of(value);
        } catch (DateTimeException | NullPointerException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid IANA time zone is required");
        }
    }

    private static final class MutableCurrency {
        private final String currency;
        private int billCount;
        private BigDecimal netExpense = ZERO;
        private BigDecimal taxAmount = ZERO;
        private BigDecimal grossExpense = ZERO;
        private BigDecimal paymentsRecordedInPeriod = ZERO;
        private BigDecimal outstandingBalance = ZERO;
        private BigDecimal current = ZERO;
        private BigDecimal days1To30 = ZERO;
        private BigDecimal days31To60 = ZERO;
        private BigDecimal days61To90 = ZERO;
        private BigDecimal over90Days = ZERO;
        private BigDecimal noDueDate = ZERO;
        private MutableCurrency(String currency) { this.currency = currency; }
        private CurrencyExpenseSummary record() {
            return new CurrencyExpenseSummary(currency, billCount, netExpense, taxAmount, grossExpense,
                paymentsRecordedInPeriod, outstandingBalance, current, days1To30, days31To60,
                days61To90, over90Days, noDueDate);
        }
    }

    private static final class MutableCategory {
        private final String currency;
        private final String category;
        private int billCount;
        private BigDecimal netExpense = ZERO;
        private BigDecimal taxAmount = ZERO;
        private BigDecimal grossExpense = ZERO;
        private MutableCategory(String currency, String category) { this.currency = currency; this.category = category; }
        private CategoryExpenseSummary record() {
            return new CategoryExpenseSummary(currency, category, billCount, netExpense, taxAmount, grossExpense);
        }
    }

    public record ExpenseReport(LocalDate fromDate, LocalDate toDate, String timeZone,
        List<CurrencyExpenseSummary> currencies, List<CategoryExpenseSummary> categories,
        String dateBasis, String reportingNotes) {}
    public record CurrencyExpenseSummary(String currency, int billCount, BigDecimal netExpense,
        BigDecimal taxAmount, BigDecimal grossExpense, BigDecimal paymentsRecordedInPeriod,
        BigDecimal outstandingBalance, BigDecimal current, BigDecimal days1To30,
        BigDecimal days31To60, BigDecimal days61To90, BigDecimal over90Days, BigDecimal noDueDate) {}
    public record CategoryExpenseSummary(String currency, String category, int billCount,
        BigDecimal netExpense, BigDecimal taxAmount, BigDecimal grossExpense) {}
}
