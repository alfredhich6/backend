package com.aicafe.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountingExpensePostingService {
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private final LedgerSourcePostingRepository postings;
    private final LedgerSourcePostingAttemptRepository attempts;
    private final LedgerAccountMappingVersionRepository mappings;
    private final JournalEntryRepository journals;
    private final ExpenseBillRepository bills;
    private final ExpensePaymentRepository payments;

    public AccountingExpensePostingService(LedgerSourcePostingRepository postings,
            LedgerSourcePostingAttemptRepository attempts, LedgerAccountMappingVersionRepository mappings,
            JournalEntryRepository journals, ExpenseBillRepository bills, ExpensePaymentRepository payments) {
        this.postings = postings;
        this.attempts = attempts;
        this.mappings = mappings;
        this.journals = journals;
        this.bills = bills;
        this.payments = payments;
    }

    @Transactional
    public void postBill(ExpenseBill bill, String actor) {
        String legacyFingerprint = hash("EXPENSE_BILL|" + bill.getId() + "|" + bill.getDescription() + "|"
            + bill.getCategory() + "|" + bill.getIncurredDate() + "|" + bill.getCurrency() + "|"
            + value(bill.getNetAmount()) + "|" + value(bill.getTaxAmount()) + "|" + value(bill.getGrossAmount())
            + "|" + (bill.getSupplier() == null ? "" : bill.getSupplier().getId()) + "|"
            + String.valueOf(bill.getInvoiceNumber()));
        String fingerprint = "NONE".equals(bill.getTaxTreatment()) ? legacyFingerprint
            : hash("EXPENSE_BILL|" + bill.getId() + "|" + bill.getDescription() + "|"
                + bill.getCategory() + "|" + bill.getIncurredDate() + "|" + bill.getCurrency() + "|"
                + value(bill.getNetAmount()) + "|" + value(bill.getTaxAmount()) + "|" + value(bill.getGrossAmount())
                + "|" + bill.getTaxTreatment()
                + "|" + (bill.getSupplier() == null ? "" : bill.getSupplier().getId()) + "|"
                + String.valueOf(bill.getInvoiceNumber()));
        process("EXPENSE_BILL", bill.getId().toString(), "BILL", bill.getCurrency(), fingerprint, actor,
            () -> buildBill(bill));
    }

    @Transactional
    public void retryBill(UUID billId, String actor) {
        ExpenseBill bill = bills.findById(billId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expense bill not found"));
        postBill(bill, actor);
    }

    @Transactional
    public void postPayment(ExpensePayment payment, String actor) {
        String fingerprint = hash("EXPENSE_PAYMENT|" + payment.getId() + "|" + payment.getExpenseId() + "|"
            + value(payment.getAmount()) + "|" + payment.getPaidAt() + "|" + payment.getMethod() + "|"
            + String.valueOf(payment.getReference()));
        process("EXPENSE_PAYMENT", payment.getId().toString(), "PAYMENT", payment.getExpenseCurrency(),
            fingerprint, actor, () -> buildPayment(payment));
    }

    @Transactional
    public void retryPayment(UUID paymentId, String actor) {
        ExpensePayment payment = payments.findById(paymentId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expense payment not found"));
        postPayment(payment, actor);
    }

    private BuildResult buildBill(ExpenseBill bill) {
        LocalDate date = bill.getIncurredDate();
        String currency = bill.getCurrency();
        if (currency == null || !currency.matches("[A-Z]{3}"))
            return BuildResult.blocked("The expense bill has no valid recorded currency.");
        BigDecimal net = money(bill.getNetAmount());
        BigDecimal tax = money(bill.getTaxAmount());
        BigDecimal gross = money(bill.getGrossAmount());
        if (net.signum() <= 0 || tax.signum() < 0 || net.add(tax).compareTo(gross) != 0)
            return BuildResult.blocked("The expense bill must have a positive net amount and gross equal to net plus tax.");
        String treatment = bill.getTaxTreatment() == null ? "UNSPECIFIED" : bill.getTaxTreatment();
        if (tax.signum() == 0 && !"NONE".equals(treatment))
            return BuildResult.blocked("A zero-tax expense must use tax treatment NONE.");
        if (tax.signum() > 0 && !List.of("RECOVERABLE", "NON_RECOVERABLE").contains(treatment))
            return BuildResult.blocked("Tax-bearing expense bills require an explicit RECOVERABLE or NON_RECOVERABLE tax treatment.");

        Resolution expense = resolveExpenseCategory(bill.getCategory(), date, currency);
        if (!expense.ok()) return BuildResult.blocked(expense.detail());
        Resolution payable = resolve("EXPENSE_PAYABLE", date, currency);
        if (!payable.ok()) return BuildResult.blocked(payable.detail());

        List<JournalLine> lines = new java.util.ArrayList<>();
        if ("RECOVERABLE".equals(treatment)) {
            Resolution recoverableTax = resolve("PURCHASE_TAX_RECOVERABLE", date, currency);
            if (!recoverableTax.ok()) return BuildResult.blocked(recoverableTax.detail());
            lines.add(new JournalLine(expense.account(), "Operating expense · " + bill.getCategory(), net, ZERO));
            lines.add(new JournalLine(recoverableTax.account(), "Recoverable purchase tax · " + bill.getDescription(), tax, ZERO));
        } else {
            BigDecimal expenseAmount = "NON_RECOVERABLE".equals(treatment) ? gross : net;
            String description = "NON_RECOVERABLE".equals(treatment)
                ? "Operating expense including non-recoverable tax · " + bill.getCategory()
                : "Operating expense · " + bill.getCategory();
            lines.add(new JournalLine(expense.account(), description, expenseAmount, ZERO));
        }
        lines.add(new JournalLine(payable.account(), "Expense payable · " + bill.getDescription(), ZERO, gross));
        return BuildResult.ready(date, currency, "Expense bill " + bill.getDescription(), lines);
    }

    private BuildResult buildPayment(ExpensePayment payment) {
        LocalDate date = payment.getPaidAt().atZone(ZoneOffset.UTC).toLocalDate();
        String currency = payment.getExpenseCurrency();
        if (currency == null || !currency.matches("[A-Z]{3}"))
            return BuildResult.blocked("The expense payment has no valid recorded currency.");
        if (payment.getAmount() == null || payment.getAmount().signum() <= 0)
            return BuildResult.blocked("The expense payment amount must be positive.");

        LedgerSourcePosting billPosting = postings.findBySourceTypeAndSourceReferenceAndEventType(
            "EXPENSE_BILL", payment.getExpenseId().toString(), "BILL").orElse(null);
        if (billPosting == null || !"POSTED".equals(billPosting.getStatus()))
            return BuildResult.blocked("The related expense bill does not have a posted accounting journal. Resolve the bill posting before posting its payment.");

        String cashKey = switch (payment.getMethod() == null ? "" : payment.getMethod()) {
            case "CASH" -> "TENDER_CASH";
            case "CARD" -> "TENDER_CARD_CLEARING";
            case "BANK_TRANSFER" -> "SUPPLIER_CASH";
            case "OTHER" -> "TENDER_OTHER_CLEARING";
            default -> null;
        };
        if (cashKey == null)
            return BuildResult.blocked("The expense payment method is unsupported for accounting.");
        Resolution payable = resolve("EXPENSE_PAYABLE", date, currency);
        if (!payable.ok()) return BuildResult.blocked(payable.detail());
        Resolution cash = resolve(cashKey, date, currency);
        if (!cash.ok()) return BuildResult.blocked(cash.detail());

        BigDecimal amount = money(payment.getAmount());
        List<JournalLine> lines = List.of(
            new JournalLine(payable.account(), "Expense payable settled", amount, ZERO),
            new JournalLine(cash.account(), "Expense payment · " + payment.getMethod(), ZERO, amount));
        return BuildResult.ready(date, currency, "Expense payment " + payment.getId(), lines);
    }

    private Resolution resolveExpenseCategory(String category, LocalDate date, String currency) {
        String suffix = category == null ? "" : category.trim().toUpperCase(Locale.ROOT)
            .replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
        String specificKey = suffix.isEmpty() ? "" : "EXPENSE_" + suffix;
        if (!specificKey.isEmpty() && mappings.findFirstByMappingKeyAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                specificKey, date).isPresent()) {
            return resolve(specificKey, date, currency);
        }
        return resolve("OPERATING_EXPENSES", date, currency);
    }

    private void process(String sourceType, String reference, String eventType, String currency,
            String fingerprint, String actor, java.util.function.Supplier<BuildResult> builder) {
        LedgerSourcePosting posting = postings.findBySourceTypeAndSourceReferenceAndEventType(
            sourceType, reference, eventType).orElse(null);
        if (posting != null && !posting.getPayloadFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "The expense source transaction changed after its accounting outcome was recorded.");
        if (posting != null && ("POSTED".equals(posting.getStatus()) || "EXCLUDED".equals(posting.getStatus()))) return;
        if (posting == null) posting = postings.saveAndFlush(
            new LedgerSourcePosting(sourceType, reference, eventType, currency, fingerprint, actor));

        BuildResult result = builder.get();
        if (result.detail() != null) {
            recordAttempt(posting, "BLOCKED", result.detail(), actor);
            return;
        }
        BigDecimal debits = result.lines().stream().map(JournalLine::getDebitAmount).reduce(ZERO, BigDecimal::add);
        BigDecimal credits = result.lines().stream().map(JournalLine::getCreditAmount).reduce(ZERO, BigDecimal::add);
        if (debits.signum() <= 0 || debits.compareTo(credits) != 0) {
            recordAttempt(posting, "BLOCKED", "The generated expense journal did not balance; no journal was posted.", actor);
            return;
        }
        JournalEntry entry = new JournalEntry(result.date(), result.currency(), result.description(),
            sourceType, reference, posting.getId(), fingerprint, actor, result.lines());
        entry.post(actor);
        JournalEntry saved = journals.saveAndFlush(entry);
        posting.markPosted(saved.getId(), actor);
        postings.saveAndFlush(posting);
        attempts.saveAndFlush(new LedgerSourcePostingAttempt(posting, posting.getAttemptCount(), "POSTED", null, actor));
    }

    private void recordAttempt(LedgerSourcePosting posting, String outcome, String detail, String actor) {
        posting.recordAttempt(outcome, detail, actor);
        postings.saveAndFlush(posting);
        attempts.saveAndFlush(new LedgerSourcePostingAttempt(posting, posting.getAttemptCount(), outcome, detail, actor));
    }

    private Resolution resolve(String key, LocalDate date, String currency) {
        LedgerAccountMappingVersion version = mappings
            .findFirstByMappingKeyAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(key, date).orElse(null);
        if (version == null) return Resolution.failed("No " + key + " account mapping is effective on " + date + ".");
        LedgerAccount account = version.getAccount();
        if (!account.isActive()) return Resolution.failed("The mapped account for " + key + " is inactive. Configure a replacement mapping before retrying.");
        if (account.getCurrency() != null && !account.getCurrency().equals(currency))
            return Resolution.failed("The mapped account for " + key + " is restricted to " + account.getCurrency() + ", not " + currency + ".");
        return Resolution.ok(account);
    }

    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private BigDecimal money(BigDecimal value) {
        return value == null ? ZERO : value.setScale(2, RoundingMode.HALF_UP);
    }

    private String value(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private record Resolution(LedgerAccount account, String detail) {
        static Resolution ok(LedgerAccount account) { return new Resolution(account, null); }
        static Resolution failed(String detail) { return new Resolution(null, detail); }
        boolean ok() { return account != null; }
    }

    private record BuildResult(LocalDate date, String currency, String description,
            List<JournalLine> lines, String detail) {
        static BuildResult blocked(String detail) { return new BuildResult(null, null, null, List.of(), detail); }
        static BuildResult ready(LocalDate date, String currency, String description, List<JournalLine> lines) {
            return new BuildResult(date, currency, description, lines, null);
        }
    }
}
