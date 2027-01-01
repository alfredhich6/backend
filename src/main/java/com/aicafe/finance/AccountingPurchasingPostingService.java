package com.aicafe.finance;

import com.aicafe.purchasing.SupplierInvoice;
import com.aicafe.purchasing.SupplierPayment;
import com.aicafe.purchasing.SupplierPaymentRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountingPurchasingPostingService {
    private static final BigDecimal ZERO=BigDecimal.ZERO.setScale(2,RoundingMode.HALF_UP);
    private final LedgerSourcePostingRepository postings;
    private final LedgerSourcePostingAttemptRepository attempts;
    private final LedgerAccountMappingVersionRepository mappings;
    private final JournalEntryRepository journals;
    private final SupplierPaymentRepository payments;

    public AccountingPurchasingPostingService(LedgerSourcePostingRepository postings,
            LedgerSourcePostingAttemptRepository attempts,LedgerAccountMappingVersionRepository mappings,
            JournalEntryRepository journals,SupplierPaymentRepository payments) {
        this.postings=postings;this.attempts=attempts;this.mappings=mappings;this.journals=journals;this.payments=payments;
    }

    @Transactional
    public void postSupplierPayment(SupplierPayment payment,String actor) {
        String currency=payment.getCurrency();
        // The Purchasing request fingerprint is persisted with the immutable payment and
        // already covers the payment date, method, reference, notes and sorted invoice allocations.
        // Reconstructing it from ORM-loaded associations can produce a different byte sequence
        // between the initial save and a later retry, incorrectly preventing recovery from BLOCKED.
        String fingerprint=payment.getPayloadFingerprint();
        if(fingerprint==null||!fingerprint.matches("[0-9a-f]{64}"))
            throw new IllegalStateException("The recorded supplier payment has no valid immutable payload fingerprint.");
        process(payment.getId().toString(),payment.getPaymentDate(),currency,fingerprint,actor,()->build(payment));
    }

    @Transactional
    public void retrySupplierPayment(UUID paymentId,String actor) {
        SupplierPayment payment=payments.findById(paymentId)
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Supplier payment not found"));
        postSupplierPayment(payment,actor);
    }

    private BuildResult build(SupplierPayment payment) {
        LocalDate date=payment.getPaymentDate();
        String currency=payment.getCurrency();
        if(currency==null||!currency.matches("[A-Z]{3}"))
            return BuildResult.blocked("The supplier payment has no valid recorded currency.");
        if(payment.getAmount()==null||payment.getAmount().signum()<=0)
            return BuildResult.blocked("The supplier payment amount must be positive.");
        if(payment.getAllocations()==null||payment.getAllocations().isEmpty())
            return BuildResult.blocked("The supplier payment has no invoice allocations.");
        BigDecimal allocated=ZERO;
        List<JournalLine> lines=new ArrayList<>();
        for(var allocation:payment.getAllocations()) {
            SupplierInvoice invoice=allocation.getSupplierInvoice();
            if(invoice==null||!invoice.getSupplier().getId().equals(payment.getSupplier().getId()))
                return BuildResult.blocked("A payment allocation does not belong to the payment supplier.");
            if(!currency.equals(invoice.getCurrency()))
                return BuildResult.blocked("The payment and allocated invoice currencies differ; no exchange rate is inferred.");
            LedgerSourcePosting invoicePosting=postings.findBySourceTypeAndSourceReferenceAndEventType(
                "SUPPLIER_INVOICE",invoice.getId().toString(),"INVOICE").orElse(null);
            if(invoicePosting==null||!"POSTED".equals(invoicePosting.getStatus()))
                return BuildResult.blocked("Supplier invoice "+invoice.getInvoiceNumber()+" does not yet have a posted accounting journal. Resolve its invoice posting before posting this payment.");
            if("DRAFT".equals(invoice.getStatus())||"VOID".equals(invoice.getStatus()))
                return BuildResult.blocked("A payment is allocated to a draft or void supplier invoice.");
            if(allocation.getAmount()==null||allocation.getAmount().signum()<=0)
                return BuildResult.blocked("A supplier payment allocation is not positive.");
            allocated=allocated.add(allocation.getAmount());
        }
        allocated=allocated.setScale(2,RoundingMode.HALF_UP);
        BigDecimal amount=payment.getAmount().setScale(2,RoundingMode.HALF_UP);
        if(allocated.compareTo(amount)!=0)
            return BuildResult.blocked("The sum of supplier invoice allocations does not equal the recorded payment amount.");
        Resolution payable=resolve("SUPPLIER_PAYABLE",date,currency);
        if(!payable.ok())return BuildResult.blocked(payable.detail());
        Resolution cash=resolve("SUPPLIER_CASH",date,currency);
        if(!cash.ok())return BuildResult.blocked(cash.detail());
        lines.add(new JournalLine(payable.account(),"Supplier payable settled · "+payment.getSupplier().getName(),amount,ZERO));
        lines.add(new JournalLine(cash.account(),"Supplier payment · "+payment.getMethod(),ZERO,amount));
        return BuildResult.ready(date,currency,"Supplier payment "+(payment.getReference()==null?payment.getId().toString():payment.getReference()),lines);
    }

    private void process(String reference,LocalDate date,String currency,String fingerprint,String actor,
            java.util.function.Supplier<BuildResult> builder) {
        LedgerSourcePosting posting=postings.findBySourceTypeAndSourceReferenceAndEventType(
            "SUPPLIER_PAYMENT",reference,"PAYMENT").orElse(null);
        if(posting!=null&&!posting.getPayloadFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The supplier payment changed after its accounting outcome was recorded.");
        if(posting!=null&&("POSTED".equals(posting.getStatus())||"EXCLUDED".equals(posting.getStatus())))return;
        if(posting==null)posting=postings.saveAndFlush(new LedgerSourcePosting(
            "SUPPLIER_PAYMENT",reference,"PAYMENT",currency,fingerprint,actor));
        BuildResult result=builder.get();
        if(result.detail()!=null) {
            recordAttempt(posting,"BLOCKED",result.detail(),actor);
            return;
        }
        BigDecimal debits=result.lines().stream().map(JournalLine::getDebitAmount).reduce(ZERO,BigDecimal::add);
        BigDecimal credits=result.lines().stream().map(JournalLine::getCreditAmount).reduce(ZERO,BigDecimal::add);
        if(debits.signum()<=0||debits.compareTo(credits)!=0) {
            recordAttempt(posting,"BLOCKED","The generated supplier payment journal did not balance; no journal was posted.",actor);
            return;
        }
        JournalEntry entry=new JournalEntry(result.date(),result.currency(),result.description(),
            "SUPPLIER_PAYMENT",reference,posting.getId(),fingerprint,actor,result.lines());
        entry.post(actor);
        JournalEntry saved=journals.saveAndFlush(entry);
        posting.markPosted(saved.getId(),actor);
        postings.saveAndFlush(posting);
        attempts.saveAndFlush(new LedgerSourcePostingAttempt(posting,posting.getAttemptCount(),"POSTED",null,actor));
    }

    private void recordAttempt(LedgerSourcePosting posting,String outcome,String detail,String actor) {
        posting.recordAttempt(outcome,detail,actor);
        postings.saveAndFlush(posting);
        attempts.saveAndFlush(new LedgerSourcePostingAttempt(posting,posting.getAttemptCount(),outcome,detail,actor));
    }

    private Resolution resolve(String key,LocalDate date,String currency) {
        LedgerAccountMappingVersion version=mappings.findFirstByMappingKeyAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(key,date).orElse(null);
        if(version==null)return Resolution.failed("No "+key+" account mapping is effective on "+date+".");
        LedgerAccount account=version.getAccount();
        if(!account.isActive())return Resolution.failed("The mapped account for "+key+" is inactive. Configure a replacement mapping before retrying.");
        if(account.getCurrency()!=null&&!account.getCurrency().equals(currency))
            return Resolution.failed("The mapped account for "+key+" is restricted to "+account.getCurrency()+", not "+currency+".");
        return Resolution.ok(account);
    }

    private String hash(String value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }
    private record Resolution(LedgerAccount account,String detail) {
        static Resolution ok(LedgerAccount account){return new Resolution(account,null);}
        static Resolution failed(String detail){return new Resolution(null,detail);}
        boolean ok(){return account!=null;}
    }
    private record BuildResult(LocalDate date,String currency,String description,List<JournalLine> lines,String detail) {
        static BuildResult blocked(String detail){return new BuildResult(null,null,null,List.of(),detail);}
        static BuildResult ready(LocalDate date,String currency,String description,List<JournalLine> lines){return new BuildResult(date,currency,description,lines,null);}
    }
}
