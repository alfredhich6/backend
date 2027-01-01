package com.aicafe.finance;

import com.aicafe.purchasing.SupplierCreditNote;
import com.aicafe.purchasing.SupplierCreditNoteRepository;
import com.aicafe.purchasing.SupplierInvoice;
import com.aicafe.purchasing.SupplierInvoiceRepository;
import com.aicafe.purchasing.SupplierPayment;
import com.aicafe.purchasing.SupplierPaymentRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only, evidence-based reconciliation of posted supplier subledger events
 * against the historically mapped Supplier Payable control account.
 */
@Service
public class AccountingPayableReconciliationService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private final SupplierInvoiceRepository invoices;
    private final SupplierCreditNoteRepository credits;
    private final SupplierPaymentRepository payments;
    private final LedgerSourcePostingRepository sourcePostings;
    private final LedgerAccountMappingVersionRepository mappings;
    private final JournalEntryRepository journals;

    public AccountingPayableReconciliationService(SupplierInvoiceRepository invoices,
            SupplierCreditNoteRepository credits, SupplierPaymentRepository payments,
            LedgerSourcePostingRepository sourcePostings, LedgerAccountMappingVersionRepository mappings,
            JournalEntryRepository journals) {
        this.invoices = invoices;
        this.credits = credits;
        this.payments = payments;
        this.sourcePostings = sourcePostings;
        this.mappings = mappings;
        this.journals = journals;
    }

    @Transactional(readOnly = true)
    public ReconciliationView reconcile(LocalDate asOfDate) {
        LocalDate asOf = asOfDate == null ? LocalDate.now(java.time.ZoneOffset.UTC) : asOfDate;
        Map<String, CurrencyAccumulator> totals = new LinkedHashMap<>();
        List<PendingPostingView> pending = new ArrayList<>();
        Map<String, LedgerSourcePosting> postingIndex = new LinkedHashMap<>();
        for (LedgerSourcePosting posting : sourcePostings.findAllBySourceTypeInAndEventTypeIn(
                List.of("SUPPLIER_INVOICE", "SUPPLIER_CREDIT_NOTE", "SUPPLIER_PAYMENT"),
                List.of("INVOICE", "CREDIT_NOTE", "PAYMENT"))) {
            postingIndex.put(postingKey(posting.getSourceType(), posting.getSourceReference(), posting.getEventType()), posting);
        }

        for (SupplierInvoice invoice : invoices.findAll()) {
            if ("DRAFT".equals(invoice.getStatus()) || "VOID".equals(invoice.getStatus())
                    || invoice.getInvoiceDate().isAfter(asOf)) continue;
            var posting = postingIndex.get(postingKey("SUPPLIER_INVOICE", invoice.getId().toString(), "INVOICE"));
            recordPostingState(pending, "SUPPLIER_INVOICE", invoice.getId(), invoice.getInvoiceNumber(),
                    invoice.getSupplier().getName(), invoice.getCurrency(), invoice.getInvoiceDate(),
                    posting == null ? "MISSING" : posting.getStatus(), posting == null ? "No source-posting record exists." : posting.getDetail());
            if (posting != null && "POSTED".equals(posting.getStatus())) {
                totals.computeIfAbsent(invoice.getCurrency(), CurrencyAccumulator::new)
                    .addSupplier(invoice.getSupplier().getId(), invoice.getSupplier().getName(), invoice.getTotalAmount());
            }
        }

        for (SupplierCreditNote credit : credits.findAll()) {
            if (!"RECORDED".equals(credit.getStatus()) || credit.getCreditDate().isAfter(asOf)) continue;
            var posting = postingIndex.get(postingKey("SUPPLIER_CREDIT_NOTE", credit.getId().toString(), "CREDIT_NOTE"));
            recordPostingState(pending, "SUPPLIER_CREDIT_NOTE", credit.getId(), credit.getCreditNoteNumber(),
                    credit.getSupplier().getName(), credit.getCurrency(), credit.getCreditDate(),
                    posting == null ? "MISSING" : posting.getStatus(), posting == null ? "No source-posting record exists." : posting.getDetail());
            if (posting != null && "POSTED".equals(posting.getStatus())) {
                totals.computeIfAbsent(credit.getCurrency(), CurrencyAccumulator::new)
                    .addSupplier(credit.getSupplier().getId(), credit.getSupplier().getName(), credit.getTotalCreditAmount().negate());
            }
        }

        for (SupplierPayment payment : payments.findAll()) {
            if (payment.getPaymentDate().isAfter(asOf)) continue;
            var posting = postingIndex.get(postingKey("SUPPLIER_PAYMENT", payment.getId().toString(), "PAYMENT"));
            recordPostingState(pending, "SUPPLIER_PAYMENT", payment.getId(),
                    payment.getReference() == null ? payment.getId().toString() : payment.getReference(),
                    payment.getSupplier().getName(), payment.getCurrency(), payment.getPaymentDate(),
                    posting == null ? "MISSING" : posting.getStatus(), posting == null ? "No source-posting record exists." : posting.getDetail());
            if (posting != null && "POSTED".equals(posting.getStatus())) {
                totals.computeIfAbsent(payment.getCurrency(), CurrencyAccumulator::new)
                    .addSupplier(payment.getSupplier().getId(), payment.getSupplier().getName(), payment.getAmount().negate());
            }
        }

        List<LedgerAccountMappingVersion> payableMappings = mappings.findAllByOrderByMappingKeyAscEffectiveFromDesc()
            .stream().filter(m -> "SUPPLIER_PAYABLE".equals(m.getMappingKey()) && !m.getEffectiveFrom().isAfter(asOf))
            .sorted(Comparator.comparing(LedgerAccountMappingVersion::getEffectiveFrom)).toList();

        boolean mappingMissing = payableMappings.isEmpty();
        if (!mappingMissing) {
            for (JournalEntry journal : journals.findAllByStatusAndEffectiveDateLessThanEqualOrderByEffectiveDateAsc("POSTED", asOf)) {
                LedgerAccountMappingVersion mapping = mappingFor(payableMappings, journal.getEffectiveDate());
                if (mapping == null) continue;
                for (JournalLine line : journal.getLines()) {
                    if (line.getAccount().getId().equals(mapping.getAccount().getId())) {
                        CurrencyAccumulator bucket = totals.computeIfAbsent(journal.getCurrency(), CurrencyAccumulator::new);
                        bucket.glBalance = bucket.glBalance.add(line.getCreditAmount()).subtract(line.getDebitAmount());
                    }
                }
            }
        }

        List<CurrencyView> currencies = totals.values().stream()
            .sorted(Comparator.comparing(x -> x.currency))
            .map(x -> x.view(mappingMissing)).toList();
        pending.sort(Comparator.comparing(PendingPostingView::currency).thenComparing(PendingPostingView::effectiveDate));
        return new ReconciliationView(asOf, currencies, pending,
            mappingMissing ? "No effective SUPPLIER_PAYABLE mapping exists on or before this date; GL comparison is unavailable."
                : "GL balance uses posted journal lines on the account mapped to SUPPLIER_PAYABLE on each journal effective date. Liability balance is credits less debits.");
    }

    private String postingKey(String sourceType, String sourceReference, String eventType) {
        return sourceType + "|" + sourceReference + "|" + eventType;
    }

    private LedgerAccountMappingVersion mappingFor(List<LedgerAccountMappingVersion> versions, LocalDate date) {
        LedgerAccountMappingVersion selected = null;
        for (LedgerAccountMappingVersion version : versions) {
            if (!version.getEffectiveFrom().isAfter(date)) selected = version;
            else break;
        }
        return selected;
    }

    private void recordPostingState(List<PendingPostingView> pending, String type, UUID id, String reference,
            String supplier, String currency, LocalDate date, String status, String detail) {
        if (!"POSTED".equals(status)) pending.add(new PendingPostingView(type, id, reference, supplier,
            currency, date, status, detail));
    }

    private static final class CurrencyAccumulator {
        private final String currency;
        private BigDecimal subledgerBalance = ZERO;
        private BigDecimal glBalance = ZERO;
        private final Map<UUID, SupplierAccumulator> suppliers = new LinkedHashMap<>();
        private CurrencyAccumulator(String currency) { this.currency = currency; }
        private void addSupplier(UUID id, String name, BigDecimal amount) {
            SupplierAccumulator supplier = suppliers.computeIfAbsent(id, ignored -> new SupplierAccumulator(id, name));
            supplier.balance = supplier.balance.add(amount);
            subledgerBalance = subledgerBalance.add(amount);
        }
        private CurrencyView view(boolean mappingMissing) {
            List<SupplierBalanceView> rows = suppliers.values().stream()
                .sorted(Comparator.comparing(x -> x.name, String.CASE_INSENSITIVE_ORDER))
                .map(x -> new SupplierBalanceView(x.id, x.name, x.balance)).toList();
            BigDecimal difference = mappingMissing ? null : subledgerBalance.subtract(glBalance);
            String status = mappingMissing ? "UNMAPPED" : difference.signum() == 0 ? "RECONCILED" : "DIFFERENCE";
            return new CurrencyView(currency, subledgerBalance, mappingMissing ? null : glBalance,
                difference, status, rows);
        }
    }
    private static final class SupplierAccumulator {
        private final UUID id; private final String name; private BigDecimal balance = ZERO;
        private SupplierAccumulator(UUID id, String name) { this.id=id; this.name=name; }
    }

    public record ReconciliationView(LocalDate asOfDate, List<CurrencyView> currencies,
        List<PendingPostingView> pendingPostings, String accountingBasis) {}
    public record CurrencyView(String currency, BigDecimal postedSubledgerBalance,
        BigDecimal postedGeneralLedgerBalance, BigDecimal difference, String status,
        List<SupplierBalanceView> suppliers) {}
    public record SupplierBalanceView(UUID supplierId, String supplierName, BigDecimal postedPayableBalance) {}
    public record PendingPostingView(String sourceType, UUID sourceId, String sourceReference,
        String supplierName, String currency, LocalDate effectiveDate, String status, String detail) {}
}
