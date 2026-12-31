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
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExpenseReportingService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final int MAX_DAYS = 366;
    private static final int MAX_BILLS = 5000;
    private static final int MAX_PAYMENTS = 10000;

    private final ExpenseBillRepository bills;
    private final ExpensePaymentRepository payments;

    public ExpenseReportingService(ExpenseBillRepository bills, ExpensePaymentRepository payments) {
        this.bills = bills;
        this.payments = payments;
    }

    @Transactional(readOnly = true)
    public ExpenseReport report(LocalDate fromDate, LocalDate toDate, String timeZoneValue) {
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid inclusive date range is required");
        if (ChronoUnit.DAYS.between(fromDate, toDate) + 1 > MAX_DAYS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The reporting range cannot exceed 366 days");
        ZoneId zone = zone(timeZoneValue);
        Instant start = fromDate.atStartOfDay(zone).toInstant();
        Instant end = toDate.plusDays(1).atStartOfDay(zone).toInstant();

        Page<ExpenseBill> billPage = bills.findAllByIncurredDateGreaterThanEqualAndIncurredDateLessThan(
            fromDate, toDate.plusDays(1),
            PageRequest.of(0, MAX_BILLS + 1, Sort.by(Sort.Direction.ASC, "incurredDate")));
        if (billPage.getTotalElements() > MAX_BILLS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This range contains more than 5,000 expense bills. Narrow the date range to keep the report complete.");

        List<ExpenseBill> periodBills = billPage.getContent();
        List<UUID> billIds = periodBills.stream().map(ExpenseBill::getId).toList();
        Map<UUID, BigDecimal> paidByBill = new java.util.HashMap<>();
        if (!billIds.isEmpty()) {
            for (Object[] row : payments.totalsByExpenseIds(billIds)) {
                paidByBill.put((UUID) row[0], (BigDecimal) row[1]);
            }
        }

        Map<String, MutableCurrency> currencyTotals = new TreeMap<>();
        Map<String, MutableCategory> categoryTotals = new TreeMap<>();
        LocalDate today = LocalDate.now(zone);
        for (ExpenseBill bill : periodBills) {
            String currency = bill.getCurrency();
            MutableCurrency summary = currencyTotals.computeIfAbsent(currency, MutableCurrency::new);
            BigDecimal net = amount(bill.getNetAmount());
            BigDecimal tax = amount(bill.getTaxAmount());
            BigDecimal gross = amount(bill.getGrossAmount());
            BigDecimal paid = paidByBill.getOrDefault(bill.getId(), ZERO);
            BigDecimal outstanding = gross.subtract(paid).max(ZERO);
            summary.billCount++;
            summary.netAmount = summary.netAmount.add(net);
            summary.taxAmount = summary.taxAmount.add(tax);
            summary.grossAmount = summary.grossAmount.add(gross);
            summary.paidAgainstPeriodBillsToDate = summary.paidAgainstPeriodBillsToDate.add(paid);
            summary.outstandingNow = summary.outstandingNow.add(outstanding);
            if (outstanding.signum() > 0 && bill.getDueDate() != null && bill.getDueDate().isBefore(today)) {
                summary.overdueBillCount++;
                summary.overdueOutstanding = summary.overdueOutstanding.add(outstanding);
            }

            String categoryKey = currency + "|" + bill.getCategory();
            MutableCategory category = categoryTotals.computeIfAbsent(categoryKey,
                ignored -> new MutableCategory(currency, bill.getCategory()));
            category.billCount++;
            category.netAmount = category.netAmount.add(net);
            category.taxAmount = category.taxAmount.add(tax);
            category.grossAmount = category.grossAmount.add(gross);
            category.outstandingNow = category.outstandingNow.add(outstanding);
        }

        Page<ExpensePayment> paymentPage = payments.findAllByPaidAtGreaterThanEqualAndPaidAtLessThan(
            start, end, PageRequest.of(0, MAX_PAYMENTS + 1, Sort.by(Sort.Direction.ASC, "paidAt")));
        if (paymentPage.getTotalElements() > MAX_PAYMENTS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This range contains more than 10,000 expense payments. Narrow the date range to keep the report complete.");

        Map<String, MutablePaymentMethod> paymentMethods = new TreeMap<>();
        for (ExpensePayment payment : paymentPage.getContent()) {
            String currency = payment.getExpenseCurrency();
            MutableCurrency summary = currencyTotals.computeIfAbsent(currency, MutableCurrency::new);
            summary.paymentsRecordedInPeriod = summary.paymentsRecordedInPeriod.add(amount(payment.getAmount()));
            summary.paymentCount++;
            String key = currency + "|" + payment.getMethod();
            MutablePaymentMethod method = paymentMethods.computeIfAbsent(key,
                ignored -> new MutablePaymentMethod(currency, payment.getMethod()));
            method.amount = method.amount.add(amount(payment.getAmount()));
            method.paymentCount++;
        }

        List<CurrencyExpenseSummary> currencies = currencyTotals.values().stream().map(MutableCurrency::toRecord).toList();
        List<CategoryExpenseSummary> categories = categoryTotals.values().stream().map(MutableCategory::toRecord).toList();
        List<PaymentMethodSummary> methods = paymentMethods.values().stream().map(MutablePaymentMethod::toRecord).toList();
        return new ExpenseReport(fromDate, toDate, zone.getId(), periodBills.size(), paymentPage.getTotalElements(),
            currencies, categories, methods,
            "Expense bills are grouped by incurred date. Paid-against-bills and outstanding balances reflect the current state of those bills; payments recorded in the selected period are shown separately by payment date.",
            "Amounts remain separated by currency. Expense records are not subtracted from ingredient contribution because expense categories may overlap with ingredient COGS; no net-profit figure is calculated.");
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
        private int overdueBillCount;
        private int paymentCount;
        private BigDecimal netAmount = ZERO;
        private BigDecimal taxAmount = ZERO;
        private BigDecimal grossAmount = ZERO;
        private BigDecimal paidAgainstPeriodBillsToDate = ZERO;
        private BigDecimal outstandingNow = ZERO;
        private BigDecimal overdueOutstanding = ZERO;
        private BigDecimal paymentsRecordedInPeriod = ZERO;
        private MutableCurrency(String currency) { this.currency = currency; }
        private CurrencyExpenseSummary toRecord() {
            return new CurrencyExpenseSummary(currency, billCount, netAmount, taxAmount, grossAmount,
                paidAgainstPeriodBillsToDate, outstandingNow, overdueBillCount, overdueOutstanding,
                paymentCount, paymentsRecordedInPeriod);
        }
    }

    private static final class MutableCategory {
        private final String currency;
        private final String category;
        private int billCount;
        private BigDecimal netAmount = ZERO;
        private BigDecimal taxAmount = ZERO;
        private BigDecimal grossAmount = ZERO;
        private BigDecimal outstandingNow = ZERO;
        private MutableCategory(String currency, String category) { this.currency = currency; this.category = category; }
        private CategoryExpenseSummary toRecord() {
            return new CategoryExpenseSummary(currency, category, billCount, netAmount, taxAmount, grossAmount, outstandingNow);
        }
    }

    private static final class MutablePaymentMethod {
        private final String currency;
        private final String method;
        private int paymentCount;
        private BigDecimal amount = ZERO;
        private MutablePaymentMethod(String currency, String method) { this.currency = currency; this.method = method; }
        private PaymentMethodSummary toRecord() { return new PaymentMethodSummary(currency, method, paymentCount, amount); }
    }

    public record ExpenseReport(LocalDate fromDate, LocalDate toDate, String timeZone,
        int billCount, long paymentCount, List<CurrencyExpenseSummary> currencies,
        List<CategoryExpenseSummary> categories, List<PaymentMethodSummary> paymentsByMethod,
        String reportingBasis, String reportingNotes) {}
    public record CurrencyExpenseSummary(String currency, int billCount, BigDecimal netAmount,
        BigDecimal taxAmount, BigDecimal grossAmount, BigDecimal paidAgainstPeriodBillsToDate,
        BigDecimal outstandingNow, int overdueBillCount, BigDecimal overdueOutstanding,
        int paymentCount, BigDecimal paymentsRecordedInPeriod) {}
    public record CategoryExpenseSummary(String currency, String category, int billCount,
        BigDecimal netAmount, BigDecimal taxAmount, BigDecimal grossAmount, BigDecimal outstandingNow) {}
    public record PaymentMethodSummary(String currency, String method, int paymentCount, BigDecimal amount) {}
}
