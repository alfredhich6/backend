package com.aicafe.finance;

import com.aicafe.purchasing.SupplierInvoice;
import com.aicafe.inventory.InventoryValuationService;
import com.aicafe.inventory.Ingredient;
import com.aicafe.inventory.InventoryLocation;
import com.aicafe.purchasing.SupplierInvoiceLine;
import com.aicafe.purchasing.SupplierInvoiceRepository;
import com.aicafe.purchasing.SupplierInvoiceLineRepository;
import com.aicafe.purchasing.PurchaseOrderReceiptLine;
import com.aicafe.purchasing.PurchaseOrderReceiptLineRepository;
import com.aicafe.purchasing.SupplierPayment;
import com.aicafe.purchasing.SupplierPaymentRepository;
import com.aicafe.purchasing.SupplierCreditNote;
import com.aicafe.purchasing.SupplierCreditNoteRepository;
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
    private final SupplierCreditNoteRepository creditNotes;
    private final SupplierInvoiceRepository invoices;
    private final SupplierInvoiceLineRepository invoiceLines;
    private final PurchaseOrderReceiptLineRepository receiptLines;
    private final InventoryValuationService inventoryValuation;

    public AccountingPurchasingPostingService(LedgerSourcePostingRepository postings,
            LedgerSourcePostingAttemptRepository attempts,LedgerAccountMappingVersionRepository mappings,
            JournalEntryRepository journals,SupplierPaymentRepository payments,SupplierInvoiceRepository invoices,
            SupplierInvoiceLineRepository invoiceLines,PurchaseOrderReceiptLineRepository receiptLines,
            SupplierCreditNoteRepository creditNotes,InventoryValuationService inventoryValuation) {
        this.postings=postings;this.attempts=attempts;this.mappings=mappings;this.journals=journals;this.payments=payments;
        this.invoices=invoices;this.invoiceLines=invoiceLines;this.receiptLines=receiptLines;this.creditNotes=creditNotes;
        this.inventoryValuation=inventoryValuation;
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


    @Transactional
    public void postSupplierInvoice(SupplierInvoice invoice,String actor) {
        String fingerprint=invoiceFingerprint(invoice);
        processInvoice(invoice,fingerprint,actor);
    }

    @Transactional
    public void retrySupplierInvoice(UUID invoiceId,String actor) {
        SupplierInvoice invoice=invoices.findById(invoiceId)
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Supplier invoice not found"));
        postSupplierInvoice(invoice,actor);
    }

    @Transactional
    public void postSupplierCreditNote(SupplierCreditNote creditNote,String actor) {
        String taxTreatment=creditNote.getSupplierInvoice().getTaxTreatment();
        StringBuilder value=new StringBuilder("SUPPLIER_CREDIT_NOTE|").append(creditNote.getId())
            .append("|").append(creditNote.getCreditNoteNumber()).append("|").append(creditNote.getCreditDate())
            .append("|").append(creditNote.getCurrency());
        if("RECOVERABLE".equals(taxTreatment)||"NON_RECOVERABLE".equals(taxTreatment))
            value.append("|").append(taxTreatment);
        value.append("|").append(creditNote.getTaxCreditAmount()).append("|").append(creditNote.getTotalCreditAmount());
        for(var line:creditNote.getLines()) {
            value.append("|").append(line.getId()).append("|").append(line.getSupplierInvoiceLine().getId())
                .append("|").append(line.getCreditedQuantity()).append("|").append(line.getCreditAmount());
        }
        String fingerprint=hash(value.toString());
        processCreditNote(creditNote,fingerprint,actor);
    }

    @Transactional
    public void retrySupplierCreditNote(UUID creditNoteId,String actor) {
        SupplierCreditNote creditNote=creditNotes.findById(creditNoteId)
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Supplier credit note not found"));
        postSupplierCreditNote(creditNote,actor);
    }

    private void processCreditNote(SupplierCreditNote creditNote,String fingerprint,String actor) {
        String reference=creditNote.getId().toString();
        LedgerSourcePosting posting=postings.findBySourceTypeAndSourceReferenceAndEventType(
            "SUPPLIER_CREDIT_NOTE",reference,"CREDIT_NOTE").orElse(null);
        if(posting!=null&&!posting.getPayloadFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The supplier credit note changed after its accounting outcome was recorded.");
        if(posting!=null&&("POSTED".equals(posting.getStatus())||"EXCLUDED".equals(posting.getStatus())))return;
        if(posting==null)posting=postings.saveAndFlush(new LedgerSourcePosting(
            "SUPPLIER_CREDIT_NOTE",reference,"CREDIT_NOTE",creditNote.getCurrency(),fingerprint,actor));

        BuildResult result=buildCreditNote(creditNote);
        if(result.detail()!=null) {
            recordAttempt(posting,"BLOCKED",result.detail(),actor);
            return;
        }
        BigDecimal debits=result.lines().stream().map(JournalLine::getDebitAmount).reduce(ZERO,BigDecimal::add);
        BigDecimal credits=result.lines().stream().map(JournalLine::getCreditAmount).reduce(ZERO,BigDecimal::add);
        if(debits.signum()<=0||debits.compareTo(credits)!=0) {
            recordAttempt(posting,"BLOCKED","The generated supplier credit note journal did not balance; no journal was posted.",actor);
            return;
        }
        JournalEntry entry=new JournalEntry(result.date(),result.currency(),result.description(),
            "SUPPLIER_CREDIT_NOTE",reference,posting.getId(),fingerprint,actor,result.lines());
        entry.post(actor);
        JournalEntry saved=journals.saveAndFlush(entry);
        posting.markPosted(saved.getId(),actor);
        postings.saveAndFlush(posting);
        attempts.saveAndFlush(new LedgerSourcePostingAttempt(posting,posting.getAttemptCount(),"POSTED",null,actor));
    }

    private BuildResult buildCreditNote(SupplierCreditNote creditNote) {
        if(!"RECORDED".equals(creditNote.getStatus()))
            return BuildResult.blocked("Only recorded supplier credit notes can be posted to the accounting ledger.");
        if(creditNote.getCurrency()==null||!creditNote.getCurrency().matches("[A-Z]{3}"))
            return BuildResult.blocked("The supplier credit note has no valid recorded currency.");
        SupplierInvoice invoice=creditNote.getSupplierInvoice();
        if(invoice==null||!creditNote.getSupplier().getId().equals(invoice.getSupplier().getId()))
            return BuildResult.blocked("The supplier credit note is not linked to an invoice for the same supplier.");
        BigDecimal taxCredit=creditNote.getTaxCreditAmount()==null?ZERO:creditNote.getTaxCreditAmount().setScale(2,RoundingMode.HALF_UP);
        if(taxCredit.signum()>0&&!"RECOVERABLE".equals(invoice.getTaxTreatment()))
            return BuildResult.blocked("Supplier credit-note tax can only reverse tax originally posted to the recoverable purchase-tax asset. Non-recoverable tax credits require inventory/COGS allocation; no value is inferred.");
        if(taxCredit.signum()>0&&invoice.getTaxAmount().compareTo(taxCredit)<0)
            return BuildResult.blocked("The supplier credit-note tax credit exceeds the original invoice tax.");
        if(!creditNote.getCurrency().equals(invoice.getCurrency()))
            return BuildResult.blocked("The supplier credit note and invoice currencies differ; no exchange rate is inferred.");
        LedgerSourcePosting invoicePosting=postings.findBySourceTypeAndSourceReferenceAndEventType(
            "SUPPLIER_INVOICE",invoice.getId().toString(),"INVOICE").orElse(null);
        if(invoicePosting==null||!"POSTED".equals(invoicePosting.getStatus()))
            return BuildResult.blocked("The related supplier invoice does not yet have a posted accounting journal. Resolve invoice recognition before posting this credit note.");
        BigDecimal amount=creditNote.getTotalCreditAmount()==null?ZERO:creditNote.getTotalCreditAmount().setScale(2,RoundingMode.HALF_UP);
        if(amount.signum()<=0)
            return BuildResult.blocked("A supplier credit note must have a positive supported credit amount.");
        Resolution payable=resolve("SUPPLIER_PAYABLE",creditNote.getCreditDate(),creditNote.getCurrency());
        if(!payable.ok())return BuildResult.blocked(payable.detail());
        Resolution adjustment=resolve("SUPPLIER_CREDIT_NOTE_ADJUSTMENT",creditNote.getCreditDate(),creditNote.getCurrency());
        if(!adjustment.ok())return BuildResult.blocked(adjustment.detail());
        BigDecimal lineCredit=amount.subtract(taxCredit).setScale(2,RoundingMode.HALF_UP);
        if(lineCredit.signum()<0)
            return BuildResult.blocked("The supplier credit-note tax credit exceeds its total credit amount.");
        List<JournalLine> lines=new ArrayList<>();
        lines.add(new JournalLine(payable.account(),"Supplier payable reduced · "+creditNote.getCreditNoteNumber(),amount,ZERO));
        if(lineCredit.signum()>0)
            lines.add(new JournalLine(adjustment.account(),"Supplier credit note adjustment · "+creditNote.getCreditNoteNumber(),ZERO,lineCredit));
        if(taxCredit.signum()>0) {
            Resolution recoverableTax=resolve("PURCHASE_TAX_RECOVERABLE",creditNote.getCreditDate(),creditNote.getCurrency());
            if(!recoverableTax.ok())return BuildResult.blocked(recoverableTax.detail());
            lines.add(new JournalLine(recoverableTax.account(),"Recoverable supplier tax reversed · "+creditNote.getCreditNoteNumber(),ZERO,taxCredit));
        }
        return BuildResult.ready(creditNote.getCreditDate(),creditNote.getCurrency(),
            "Supplier credit note "+creditNote.getCreditNoteNumber(),lines);
    }

    private String invoiceFingerprint(SupplierInvoice invoice) {
        StringBuilder value=new StringBuilder("SUPPLIER_INVOICE|").append(invoice.getId())
            .append("|").append(invoice.getInvoiceNumber()).append("|").append(invoice.getInvoiceDate())
            .append("|").append(invoice.getCurrency()).append("|").append(invoice.getSubtotal())
            .append("|").append(invoice.getTaxAmount());
        String treatment=invoice.getTaxTreatment();
        // Preserve the pre-tax-treatment digest for historical NONE/UNSPECIFIED invoices,
        // so retrying an existing source posting does not become a false payload conflict.
        if("RECOVERABLE".equals(treatment)||"NON_RECOVERABLE".equals(treatment))
            value.append("|").append(treatment);
        for(SupplierInvoiceLine line:invoice.getLines()) {
            value.append("|").append(line.getId()).append("|").append(line.getPurchaseOrderLine().getId())
                .append("|").append(line.getQuantity()).append("|").append(line.getUnitPrice())
                .append("|").append(line.getLineTotal());
        }
        return hash(value.toString());
    }

    private void processInvoice(SupplierInvoice invoice,String fingerprint,String actor) {
        String reference=invoice.getId().toString();
        LedgerSourcePosting posting=postings.findBySourceTypeAndSourceReferenceAndEventType(
            "SUPPLIER_INVOICE",reference,"INVOICE").orElse(null);
        if(posting!=null&&!posting.getPayloadFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The supplier invoice changed after its accounting outcome was recorded.");
        if(posting!=null&&("POSTED".equals(posting.getStatus())||"EXCLUDED".equals(posting.getStatus())))return;
        if(posting==null)posting=postings.saveAndFlush(new LedgerSourcePosting(
            "SUPPLIER_INVOICE",reference,"INVOICE",invoice.getCurrency(),fingerprint,actor));

        BuildResult result=buildInvoice(invoice);
        if(result.detail()!=null) {
            recordAttempt(posting,"BLOCKED",result.detail(),actor);
            return;
        }
        BigDecimal debits=result.lines().stream().map(JournalLine::getDebitAmount).reduce(ZERO,BigDecimal::add);
        BigDecimal credits=result.lines().stream().map(JournalLine::getCreditAmount).reduce(ZERO,BigDecimal::add);
        if(debits.signum()<=0||debits.compareTo(credits)!=0) {
            recordAttempt(posting,"BLOCKED","The generated supplier invoice journal did not balance; no journal was posted.",actor);
            return;
        }
        JournalEntry entry=new JournalEntry(result.date(),result.currency(),result.description(),
            "SUPPLIER_INVOICE",reference,posting.getId(),fingerprint,actor,result.lines());
        entry.post(actor);
        JournalEntry saved=journals.saveAndFlush(entry);
        posting.markPosted(saved.getId(),actor);
        postings.saveAndFlush(posting);
        attempts.saveAndFlush(new LedgerSourcePostingAttempt(posting,posting.getAttemptCount(),"POSTED",null,actor));
    }

    private BuildResult buildInvoice(SupplierInvoice invoice) {
        if("DRAFT".equals(invoice.getStatus())||"VOID".equals(invoice.getStatus()))
            return BuildResult.blocked("Draft or void supplier invoices cannot be recognized in the accounting ledger.");
        if(invoice.getCurrency()==null||!invoice.getCurrency().matches("[A-Z]{3}"))
            return BuildResult.blocked("The supplier invoice has no valid recorded currency.");
        BigDecimal tax=invoice.getTaxAmount()==null?ZERO:invoice.getTaxAmount().setScale(2,RoundingMode.HALF_UP);
        String taxTreatment=invoice.getTaxTreatment()==null?"UNSPECIFIED":invoice.getTaxTreatment();
        if(tax.signum()==0&&!"NONE".equals(taxTreatment))
            return BuildResult.blocked("A zero-tax supplier invoice must use tax treatment NONE.");
        if(tax.signum()>0&&!"RECOVERABLE".equals(taxTreatment)&&!"NON_RECOVERABLE".equals(taxTreatment))
            return BuildResult.blocked("Tax-bearing supplier invoices require an explicit RECOVERABLE or NON_RECOVERABLE treatment.");
        if(invoice.getLines()==null||invoice.getLines().isEmpty())
            return BuildResult.blocked("The supplier invoice has no recorded lines.");

        BigDecimal subtotal=invoice.getSubtotal().setScale(2,RoundingMode.HALF_UP);
        if(subtotal.signum()<=0)return BuildResult.blocked("A supplier invoice must have a positive reconciled subtotal.");
        BigDecimal remainingTax=tax;
        BigDecimal reconciledValue=BigDecimal.ZERO;
        List<TaxAdjustment> taxAdjustments=new ArrayList<>();
        int lineIndex=0;
        for(SupplierInvoiceLine line:invoice.getLines()) {
            BigDecimal lineTax=lineIndex==invoice.getLines().size()-1?remainingTax
                :tax.multiply(line.getLineTotal()).divide(subtotal,2,RoundingMode.DOWN);
            remainingTax=remainingTax.subtract(lineTax);
            lineIndex++;
            if("DISCREPANCY".equals(line.getMatchStatus()))
                return BuildResult.blocked("Invoice line "+line.getLineNumber()+" has a recorded price or quantity discrepancy.");
            var orderLine=line.getPurchaseOrderLine();
            BigDecimal previous=invoiceLines.previouslyInvoicedForOrderLine(orderLine.getId(),invoice.getId());
            BigDecimal invoiceStart=previous;
            BigDecimal invoiceEnd=previous.add(line.getQuantity());
            BigDecimal receivedCursor=BigDecimal.ZERO;
            BigDecimal allocatedQuantity=BigDecimal.ZERO;
            BigDecimal remainingLineQuantity=line.getQuantity();
            BigDecimal remainingLineTax=lineTax;
            List<PurchaseOrderReceiptLine> receipts=receiptLines.findAllByPurchaseOrderLine_IdOrderByReceipt_ReceivedAtAsc(orderLine.getId());
            for(PurchaseOrderReceiptLine receipt:receipts) {
                BigDecimal received=receipt.getReceivedQuantity();
                BigDecimal receiptStart=receivedCursor;
                BigDecimal receiptEnd=receiptStart.add(received);
                BigDecimal overlapStart=invoiceStart.max(receiptStart);
                BigDecimal overlapEnd=invoiceEnd.min(receiptEnd);
                if(overlapEnd.compareTo(overlapStart)>0) {
                    BigDecimal overlap=overlapEnd.subtract(overlapStart);
                    if(!"POSTED_VALUED".equals(receipt.getInventoryPostingStatus())
                            ||receipt.getInventoryBaseValue()==null||receipt.getInventoryPostedQuantityBase()==null
                            ||receipt.getInventoryPostedQuantityBase().signum()<=0)
                        return BuildResult.blocked("Receipt evidence for invoice line "+line.getLineNumber()+" is not fully valued in Inventory.");
                    if(receipt.getInventoryMovementOperationId()==null)
                        return BuildResult.blocked("A valued receipt is missing its immutable Inventory movement reference.");
                    LedgerSourcePosting receiptPosting=postings.findBySourceTypeAndSourceReferenceAndEventType(
                        "INVENTORY_ADJUSTMENT",receipt.getInventoryMovementOperationId().toString(),"RECEIPT_VALUATION").orElse(null);
                    if(receiptPosting==null||!"POSTED".equals(receiptPosting.getStatus()))
                        return BuildResult.blocked("The corresponding Inventory receipt-clearing journal is not posted. Resolve the Inventory source posting before recognizing this invoice.");
                    if(!invoice.getCurrency().equals(receipt.getInventoryBaseCurrency()))
                        return BuildResult.blocked("Invoice and receipt valuation currencies differ; no exchange rate is inferred for the supplier liability journal.");
                    if(receipt.getActualUnitPrice()==null||receipt.getActualUnitPrice().compareTo(line.getUnitPrice())!=0)
                        return BuildResult.blocked("Actual receipt cost does not match invoice line "+line.getLineNumber()+"; reconcile the documented supplier cost before posting.");
                    BigDecimal portion=overlap.divide(received,12,RoundingMode.HALF_UP);
                    reconciledValue=reconciledValue.add(receipt.getInventoryBaseValue().multiply(portion));
                    allocatedQuantity=allocatedQuantity.add(overlap);

                    if("NON_RECOVERABLE".equals(taxTreatment)&&lineTax.signum()>0) {
                        BigDecimal taxPortion=overlap.compareTo(remainingLineQuantity)==0?remainingLineTax
                            :lineTax.multiply(overlap).divide(line.getQuantity(),2,RoundingMode.DOWN);
                        remainingLineTax=remainingLineTax.subtract(taxPortion);
                        remainingLineQuantity=remainingLineQuantity.subtract(overlap);
                        if(taxPortion.signum()>0) {
                            var pack=orderLine.getInventoryPurchasePack();
                            var location=orderLine.getInventoryLocation();
                            if(pack==null||location==null)
                                return BuildResult.blocked("Non-recoverable tax cannot be capitalized because the matched purchase-order line has no Inventory ingredient/location mapping.");
                            Ingredient ingredient=pack.getIngredient();
                            String blocker=inventoryValuation.supplierInvoiceTaxAdjustmentBlocker(
                                receipt.getInventoryMovementOperationId(),ingredient,location);
                            if(blocker!=null)return BuildResult.blocked("Non-recoverable tax allocation is blocked: "+blocker);
                            UUID adjustmentId=UUID.nameUUIDFromBytes(("SUPPLIER_INVOICE_TAX|"+invoice.getId()+"|"+receipt.getId())
                                .getBytes(StandardCharsets.UTF_8));
                            taxAdjustments.add(new TaxAdjustment(adjustmentId,receipt.getInventoryMovementOperationId(),
                                ingredient,location,taxPortion,"Supplier invoice "+invoice.getInvoiceNumber()
                                    +" receipt "+receipt.getId()));
                        }
                    }
                }
                receivedCursor=receiptEnd;
            }
            if(allocatedQuantity.compareTo(line.getQuantity())!=0)
                return BuildResult.blocked("Invoice line "+line.getLineNumber()+" is not fully covered by received quantities.");
            if("NON_RECOVERABLE".equals(taxTreatment)&&remainingLineTax.signum()!=0)
                return BuildResult.blocked("Non-recoverable tax could not be allocated exactly across the matched receipt quantities.");
        }
        if(remainingTax.signum()!=0)
            return BuildResult.blocked("Supplier invoice tax could not be allocated exactly across invoice lines.");
        reconciledValue=reconciledValue.setScale(2,RoundingMode.HALF_UP);
        if(reconciledValue.compareTo(subtotal)!=0)
            return BuildResult.blocked("Invoice subtotal "+subtotal+" "+invoice.getCurrency()
                +" does not equal the allocated valued receipt clearing "+reconciledValue+" "+invoice.getCurrency()+". Reconcile costs before posting.");

        Resolution clearing=resolve("INVENTORY_RECEIPT_CLEARING",invoice.getInvoiceDate(),invoice.getCurrency());
        if(!clearing.ok())return BuildResult.blocked(clearing.detail());
        Resolution payable=resolve("SUPPLIER_PAYABLE",invoice.getInvoiceDate(),invoice.getCurrency());
        if(!payable.ok())return BuildResult.blocked(payable.detail());
        List<JournalLine> lines=new ArrayList<>();
        lines.add(new JournalLine(clearing.account(),"Matched inventory receipt clearing · "+invoice.getInvoiceNumber(),subtotal,ZERO));
        if(tax.signum()>0) {
            if("RECOVERABLE".equals(taxTreatment)) {
                Resolution recoverableTax=resolve("PURCHASE_TAX_RECOVERABLE",invoice.getInvoiceDate(),invoice.getCurrency());
                if(!recoverableTax.ok())return BuildResult.blocked(recoverableTax.detail());
                lines.add(new JournalLine(recoverableTax.account(),"Recoverable supplier invoice tax · "+invoice.getInvoiceNumber(),tax,ZERO));
            } else {
                Resolution inventory=resolve("INVENTORY_ASSET",invoice.getInvoiceDate(),invoice.getCurrency());
                if(!inventory.ok())return BuildResult.blocked(inventory.detail());
                lines.add(new JournalLine(inventory.account(),"Non-recoverable supplier invoice tax capitalized to Inventory · "+invoice.getInvoiceNumber(),tax,ZERO));
            }
        }
        lines.add(new JournalLine(payable.account(),"Supplier payable · "+invoice.getInvoiceNumber(),ZERO,subtotal.add(tax)));

        // Apply only after every receipt, valuation and account mapping has passed validation.
        // The invoice journal debits Inventory for this amount; the valuation event is an audit
        // record only and is deliberately excluded from separate GL posting to avoid double counting.
        for(TaxAdjustment adjustment:taxAdjustments) {
            if(adjustment.amount().signum()>0)
                inventoryValuation.applySupplierInvoiceTaxAdjustment(adjustment.requestId(),
                    adjustment.receiptMovementOperationId(),adjustment.ingredient(),adjustment.location(),
                    adjustment.amount(),adjustment.reference(),"ACCOUNTING");
        }
        return BuildResult.ready(invoice.getInvoiceDate(),invoice.getCurrency(),
            "Supplier invoice "+invoice.getInvoiceNumber(),lines);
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
    private record TaxAdjustment(UUID requestId,UUID receiptMovementOperationId,Ingredient ingredient,
            InventoryLocation location,BigDecimal amount,String reference) {}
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
