package com.aicafe.accounting;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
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
public class GeneralLedgerService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final int MAX_LINES = 100;
    private static final int MAX_JOURNALS_FOR_TRIAL_BALANCE = 5000;

    private final LedgerAccountRepository accounts;
    private final LedgerJournalRepository journals;
    private final LedgerJournalLineRepository journalLines;

    public GeneralLedgerService(LedgerAccountRepository accounts, LedgerJournalRepository journals,
            LedgerJournalLineRepository journalLines) {
        this.accounts = accounts;
        this.journals = journals;
        this.journalLines = journalLines;
    }

    @Transactional(readOnly = true)
    public List<AccountView> accounts() {
        return accounts.findAllByOrderByAccountCodeAsc().stream().map(this::accountView).toList();
    }

    @Transactional
    public AccountView createAccount(AccountRequest request, String actor) {
        String code = request.accountCode().trim().toUpperCase(java.util.Locale.ROOT);
        if (accounts.existsByAccountCodeIgnoreCase(code))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That account code is already in use");
        LedgerAccount account = new LedgerAccount(code, request.name(), request.description(), request.accountType(), actor);
        return accountView(accounts.saveAndFlush(account));
    }

    @Transactional
    public AccountView updateAccount(UUID id, AccountRequest request, String actor) {
        LedgerAccount account = requireAccount(id);
        String code = request.accountCode().trim().toUpperCase(java.util.Locale.ROOT);
        if (!code.equalsIgnoreCase(account.getAccountCode()) && accounts.existsByAccountCodeIgnoreCase(code))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That account code is already in use");
        boolean hasPostings = journalLines.existsByAccount_Id(id);
        try {
            account.update(code, request.name(), request.description(), request.accountType(), hasPostings, actor);
        } catch (IllegalStateException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, failure.getMessage(), failure);
        }
        return accountView(accounts.saveAndFlush(account));
    }

    @Transactional
    public AccountView setAccountActive(UUID id, boolean active, String actor) {
        LedgerAccount account = requireAccount(id);
        account.setActive(active, actor);
        return accountView(accounts.saveAndFlush(account));
    }

    @Transactional(readOnly = true)
    public List<JournalView> journals() {
        List<LedgerJournal> recent = journals.findTop200ByOrderByEntryDateDescCreatedAtDesc();
        if (recent.isEmpty()) return List.of();
        Set<UUID> ids = recent.stream().map(LedgerJournal::getId).collect(java.util.stream.Collectors.toSet());
        Set<UUID> reversed = new HashSet<>(journals.findReversedOriginalIds(ids));
        return recent.stream().map(journal -> journalView(journal, reversed.contains(journal.getId()))).toList();
    }

    @Transactional
    public JournalView postJournal(JournalRequest request, String actor) {
        String fingerprint = fingerprint(request);
        LedgerJournal existing = journals.findByRequestKey(request.requestKey().trim()).orElse(null);
        if (existing != null) return existingResult(existing, fingerprint);

        List<ResolvedLine> resolved = resolveLines(request.lines(), false);
        BigDecimal debit = resolved.stream().map(line -> line.debit).reduce(ZERO, BigDecimal::add);
        BigDecimal credit = resolved.stream().map(line -> line.credit).reduce(ZERO, BigDecimal::add);
        if (debit.signum() <= 0 || debit.compareTo(credit) != 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Total debits must equal total credits and be greater than zero");

        LedgerJournal journal = new LedgerJournal(request.entryDate(), request.currency().trim().toUpperCase(java.util.Locale.ROOT),
            request.description(), request.reason(), request.reference(), request.requestKey().trim(),
            fingerprint, null, actor);
        journal.addLines(resolved.stream().map(line ->
            new LedgerJournalLine(line.account, line.description, line.debit, line.credit)).toList());
        return journalView(journals.saveAndFlush(journal), false);
    }

    @Transactional
    public JournalView reverseJournal(UUID journalId, ReversalRequest request, String actor) {
        LedgerJournal original = journals.findById(journalId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journal entry not found"));
        if (original.getReversalOf() != null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A reversal journal cannot itself be reversed");
        if (request.reversalDate().isBefore(original.getEntryDate()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reversal date cannot be before the original journal date");
        String fingerprint = reversalFingerprint(original, request);
        LedgerJournal existing = journals.findByRequestKey(request.requestKey().trim()).orElse(null);
        if (existing != null) return existingResult(existing, fingerprint);
        if (journals.findByReversalOf_Id(original.getId()).isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This journal entry has already been reversed");

        LedgerJournal reversal = new LedgerJournal(request.reversalDate(), original.getCurrency(),
            "Reversal of " + original.getDescription(), request.reason(), original.getId().toString(),
            request.requestKey().trim(), fingerprint, original, actor);
        List<LedgerJournalLine> reversedLines = original.getLines().stream().map(line ->
            new LedgerJournalLine(line.getAccount(), "Reversal: " + safe(line.getDescription()),
                line.getCreditAmount(), line.getDebitAmount())).toList();
        reversal.addLines(reversedLines);
        return journalView(journals.saveAndFlush(reversal), false);
    }

    @Transactional(readOnly = true)
    public TrialBalance trialBalance(LocalDate asOfDate) {
        if (asOfDate == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An as-of date is required");
        Page<LedgerJournal> page = journals.findAllByEntryDateLessThanEqual(asOfDate,
            PageRequest.of(0, MAX_JOURNALS_FOR_TRIAL_BALANCE + 1,
                Sort.by(Sort.Direction.ASC, "entryDate", "createdAt")));
        if (page.getTotalElements() > MAX_JOURNALS_FOR_TRIAL_BALANCE)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This trial balance contains more than 5,000 journal entries. Narrow the reporting date.");
        List<LedgerJournal> posted = page.getContent();
        Map<String, MutableCurrency> currencies = new TreeMap<>();
        for (LedgerJournal journal : posted) {
            MutableCurrency currency = currencies.computeIfAbsent(journal.getCurrency(), MutableCurrency::new);
            for (LedgerJournalLine line : journal.getLines()) {
                UUID accountId = line.getAccount().getId();
                MutableAccount account = currency.accounts.computeIfAbsent(accountId, ignored ->
                    new MutableAccount(accountId, line.getAccount().getAccountCode(),
                        line.getAccount().getName(), line.getAccount().getAccountType().name()));
                account.debits = account.debits.add(line.getDebitAmount());
                account.credits = account.credits.add(line.getCreditAmount());
            }
        }
        List<CurrencyTrialBalance> rows = currencies.values().stream().map(MutableCurrency::record).toList();
        return new TrialBalance(asOfDate, posted.size(), rows,
            "This trial balance includes manually posted general-ledger journals only. Orders, tenders, tax, tips, refunds, Purchasing, expenses and Inventory are not automatically posted. Balances are grouped by currency; no FX conversion is inferred.",
            "A balanced trial balance is not a complete set of financial statements. Opening balances and source-system posting mappings must be established before a P&L, balance sheet or cash-flow statement is presented.");
    }

    private List<ResolvedLine> resolveLines(List<JournalLineRequest> requested, boolean allowInactive) {
        if (requested == null || requested.size() < 2 || requested.size() > MAX_LINES)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A journal must contain between 2 and 100 lines");
        List<ResolvedLine> result = new ArrayList<>();
        for (JournalLineRequest line : requested) {
            if (line.debitAmount() == null || line.creditAmount() == null
                    || line.debitAmount().signum() < 0 || line.creditAmount().signum() < 0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Journal line amounts cannot be negative");
            boolean debit = line.debitAmount().signum() > 0;
            boolean credit = line.creditAmount().signum() > 0;
            if (debit == credit)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each journal line must contain either a debit or a credit, not both");
            LedgerAccount account = requireAccount(line.accountId());
            if (!allowInactive && !account.isActive())
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Inactive accounts cannot be used in new journals");
            result.add(new ResolvedLine(account, line.description(),
                line.debitAmount().setScale(2, java.math.RoundingMode.UNNECESSARY),
                line.creditAmount().setScale(2, java.math.RoundingMode.UNNECESSARY)));
        }
        return result;
    }

    private LedgerAccount requireAccount(UUID id) {
        return accounts.findById(id).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.BAD_REQUEST, "A journal account does not exist"));
    }

    private JournalView existingResult(LedgerJournal existing, String fingerprint) {
        if (!existing.getPayloadFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This request key was already used with different journal details");
        return journalView(existing, journals.findByReversalOf_Id(existing.getId()).isPresent());
    }

    private String fingerprint(JournalRequest request) {
        StringBuilder value = new StringBuilder();
        append(value, request.entryDate().toString());
        append(value, request.currency().trim().toUpperCase(java.util.Locale.ROOT));
        append(value, request.description().trim());
        append(value, request.reason().trim());
        append(value, request.reference());
        for (JournalLineRequest line : request.lines()) {
            append(value, String.valueOf(line.accountId()));
            append(value, line.description());
            append(value, line.debitAmount().setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString());
            append(value, line.creditAmount().setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString());
        }
        return sha256(value.toString());
    }

    private String reversalFingerprint(LedgerJournal original, ReversalRequest request) {
        StringBuilder value = new StringBuilder();
        append(value, "REVERSAL");
        append(value, original.getId().toString());
        append(value, request.reversalDate().toString());
        append(value, request.reason().trim());
        return sha256(value.toString());
    }

    private void append(StringBuilder target, String value) {
        String safe = value == null ? "" : value;
        target.append(safe.length()).append(':').append(safe);
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private JournalView journalView(LedgerJournal journal, boolean reversed) {
        List<JournalLineView> lines = journal.getLines().stream().map(line ->
            new JournalLineView(line.getId(), line.getLineNumber(), line.getAccount().getId(),
                line.getAccountCodeSnapshot(), line.getAccountNameSnapshot(), line.getDescription(),
                line.getDebitAmount(), line.getCreditAmount())).toList();
        BigDecimal debit = lines.stream().map(JournalLineView::debitAmount).reduce(ZERO, BigDecimal::add);
        BigDecimal credit = lines.stream().map(JournalLineView::creditAmount).reduce(ZERO, BigDecimal::add);
        return new JournalView(journal.getId(), journal.getEntryDate(), journal.getCurrency(),
            journal.getDescription(), journal.getReason(), journal.getReference(), journal.getCreatedAt(),
            journal.getPostedAt(), journal.getCreatedBy(), reversed,
            journal.getReversalOf() == null ? null : journal.getReversalOf().getId(),
            debit, credit, lines);
    }

    private AccountView accountView(LedgerAccount account) {
        return new AccountView(account.getId(), account.getAccountCode(), account.getName(),
            account.getDescription(), account.getAccountType().name(), account.isActive(),
            account.getCreatedAt(), account.getCreatedBy(), account.getUpdatedAt(), account.getUpdatedBy(),
            journalLines.existsByAccount_Id(account.getId()));
    }

    private String safe(String value) { return value == null ? "" : value; }

    private record ResolvedLine(LedgerAccount account, String description, BigDecimal debit, BigDecimal credit) {}

    private static final class MutableCurrency {
        private final String currency;
        private final Map<UUID, MutableAccount> accounts = new LinkedHashMap<>();
        private MutableCurrency(String currency) { this.currency = currency; }
        private CurrencyTrialBalance record() {
            List<TrialBalanceAccount> rows = accounts.values().stream()
                .sorted(Comparator.comparing(a -> a.accountCode))
                .map(MutableAccount::record).toList();
            BigDecimal debit = rows.stream().map(TrialBalanceAccount::debitBalance).reduce(ZERO, BigDecimal::add);
            BigDecimal credit = rows.stream().map(TrialBalanceAccount::creditBalance).reduce(ZERO, BigDecimal::add);
            return new CurrencyTrialBalance(currency, rows, debit, credit, debit.compareTo(credit) == 0);
        }
    }

    private static final class MutableAccount {
        private final UUID id;
        private final String accountCode;
        private final String name;
        private final String accountType;
        private BigDecimal debits = ZERO;
        private BigDecimal credits = ZERO;
        private MutableAccount(UUID id, String accountCode, String name, String accountType) {
            this.id = id; this.accountCode = accountCode; this.name = name; this.accountType = accountType;
        }
        private TrialBalanceAccount record() {
            BigDecimal net = debits.subtract(credits);
            return new TrialBalanceAccount(id, accountCode, name, accountType,
                net.signum() > 0 ? net : ZERO, net.signum() < 0 ? net.abs() : ZERO,
                debits, credits);
        }
    }

    public record AccountRequest(String accountCode, String name, String description, LedgerAccountType accountType) {}
    public record JournalRequest(String requestKey, LocalDate entryDate, String currency, String description,
        String reason, String reference, List<JournalLineRequest> lines) {}
    public record JournalLineRequest(UUID accountId, String description, BigDecimal debitAmount, BigDecimal creditAmount) {}
    public record ReversalRequest(String requestKey, LocalDate reversalDate, String reason) {}
    public record AccountView(UUID id, String accountCode, String name, String description, String accountType,
        boolean active, Instant createdAt, String createdBy, Instant updatedAt, String updatedBy, boolean hasPostings) {}
    public record JournalLineView(UUID id, int lineNumber, UUID accountId, String accountCode, String accountName,
        String description, BigDecimal debitAmount, BigDecimal creditAmount) {}
    public record JournalView(UUID id, LocalDate entryDate, String currency, String description, String reason,
        String reference, Instant createdAt, Instant postedAt, String createdBy, boolean reversed, UUID reversalOfId,
        BigDecimal totalDebits, BigDecimal totalCredits, List<JournalLineView> lines) {}
    public record TrialBalance(LocalDate asOfDate, int journalCount, List<CurrencyTrialBalance> currencies,
        String reportingNotes, String completenessWarning) {}
    public record CurrencyTrialBalance(String currency, List<TrialBalanceAccount> accounts,
        BigDecimal totalDebitBalances, BigDecimal totalCreditBalances, boolean balanced) {}
    public record TrialBalanceAccount(UUID accountId, String accountCode, String accountName, String accountType,
        BigDecimal debitBalance, BigDecimal creditBalance, BigDecimal debitMovements, BigDecimal creditMovements) {}
}
