package com.aicafe.finance;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.OrderRefund;
import com.aicafe.orders.OrderRefundRepository;
import com.aicafe.inventory.InventoryValuationEvent;
import com.aicafe.inventory.InventoryValuationEventRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountingSalesPostingService {
    private static final BigDecimal ZERO=BigDecimal.ZERO.setScale(2,RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED=new BigDecimal("100");
    private final LedgerSourcePostingRepository postings;
    private final LedgerSourcePostingAttemptRepository attempts;
    private final LedgerAccountMappingVersionRepository mappings;
    private final JournalEntryRepository journals;
    private final CafeOrderRepository orders;
    private final OrderRefundRepository refunds;
    private final InventoryValuationEventRepository valuationEvents;
    private final AccountingInventoryAdjustmentPostingService inventoryAdjustments;
    private final AccountingPurchasingPostingService purchasingPostings;
    private final AccountingExpensePostingService expensePostings;

    public AccountingSalesPostingService(LedgerSourcePostingRepository postings,
            LedgerSourcePostingAttemptRepository attempts,LedgerAccountMappingVersionRepository mappings,
            JournalEntryRepository journals,CafeOrderRepository orders,OrderRefundRepository refunds,
            InventoryValuationEventRepository valuationEvents, AccountingInventoryAdjustmentPostingService inventoryAdjustments,
            AccountingPurchasingPostingService purchasingPostings, AccountingExpensePostingService expensePostings) {
        this.postings=postings;this.attempts=attempts;this.mappings=mappings;this.journals=journals;this.orders=orders;this.refunds=refunds;
        this.valuationEvents=valuationEvents;this.inventoryAdjustments=inventoryAdjustments;this.purchasingPostings=purchasingPostings;
        this.expensePostings=expensePostings;
    }

    @Transactional
    public void postOrderCompletion(CafeOrder order,String actor) {
        LocalDate date=order.getUpdatedAt().atZone(ZoneOffset.UTC).toLocalDate();
        String currency=order.getSalesCurrency();
        String fingerprint=fingerprint("ORDER_SALE",order.getPublicId().toString(),date.toString(),
            value(order.getSubtotal()),value(order.getDiscountTotal()),value(order.getTotal()),String.valueOf(order.isTaxConfigured()),
            value(order.getTaxRate()),String.valueOf(order.getTaxPricingMode()),value(order.getTaxAmount()),value(order.getTipAmount()),
            String.valueOf(order.getPaymentStatus()),String.valueOf(order.getPaymentMethod()),value(order.getPaidAmount()),String.valueOf(currency));
        process("ORDER_SALE",order.getPublicId().toString(),"COMPLETION",currency,fingerprint,actor,
            ()->buildSale(order,date,currency));
    }

    @Transactional
    public void postInventoryCosting(CafeOrder order,String actor) {
        if (!"COMPLETED".equals(order.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Inventory COGS can only be posted for a completed order");
        if ("PENDING".equals(order.getInventoryCostingStatus())) return;
        String orderReference=order.getPublicId().toString();
        String valuationReference="Order "+orderReference;
        List<InventoryValuationEvent> issues=valuationEvents
            .findAllByReferenceAndEventTypeOrderByRecordedAtAsc(valuationReference,"SALE_ISSUE");
        String currency=issues.isEmpty()?order.getInventoryCogsCurrency():issues.get(0).getCurrency();
        StringBuilder evidence=new StringBuilder("INVENTORY_COGS|").append(orderReference)
            .append("|").append(order.getInventoryCostingStatus());
        for(InventoryValuationEvent event:issues) {
            evidence.append("|").append(event.getRequestId()).append("|")
                .append(event.getValueDelta().toPlainString()).append("|")
                .append(event.getCurrency()).append("|").append(event.getRecordedAt());
        }
        String payloadFingerprint=fingerprint(evidence.toString());
        process("INVENTORY_COGS",orderReference,"SALE_ISSUE",currency,payloadFingerprint,actor,()->{
            if(issues.isEmpty()) {
                return BuildResult.excluded(order.getUpdatedAt().atZone(ZoneOffset.UTC).toLocalDate(),currency,
                    "No valued physical stock issue exists for this order. Estimated shortage costs are excluded from the Inventory asset journal.");
            }
            String eventCurrency=issues.get(0).getCurrency();
            if(eventCurrency==null||!eventCurrency.matches("[A-Z]{3}")
                    ||issues.stream().anyMatch(event->!eventCurrency.equals(event.getCurrency()))) {
                return BuildResult.blocked("Inventory valuation events for this order do not share one valid base currency.");
            }
            BigDecimal actualCost=BigDecimal.ZERO;
            for(InventoryValuationEvent event:issues) {
                if(event.getValueDelta()==null||event.getValueDelta().signum()>0)
                    return BuildResult.blocked("A sale issue valuation event has an invalid positive or missing value delta.");
                actualCost=actualCost.subtract(event.getValueDelta());
            }
            actualCost=actualCost.setScale(2,RoundingMode.HALF_UP);
            if(actualCost.signum()<=0) {
                return BuildResult.excluded(issues.get(0).getRecordedAt().atZone(ZoneOffset.UTC).toLocalDate(),eventCurrency,
                    "The valued physical stock issue rounds to zero in the ledger currency; no journal was created.");
            }
            LocalDate effectiveDate=issues.get(0).getRecordedAt().atZone(ZoneOffset.UTC).toLocalDate();
            Resolution cogs=resolve("INGREDIENT_COGS",effectiveDate,eventCurrency);
            if(!cogs.ok())return BuildResult.blocked(cogs.detail());
            Resolution inventory=resolve("INVENTORY_ASSET",effectiveDate,eventCurrency);
            if(!inventory.ok())return BuildResult.blocked(inventory.detail());
            List<JournalLine> lines=new ArrayList<>();
            add(lines,cogs.account(),"Actual valued ingredient COGS",actualCost,ZERO);
            add(lines,inventory.account(),"Inventory asset relieved by sale issue",ZERO,actualCost);
            return BuildResult.ready(effectiveDate,eventCurrency,"Actual ingredient stock issues for order "+orderReference,lines);
        });
    }

    @Transactional
    public void postRefund(CafeOrder order,OrderRefund refund,String actor) {
        LocalDate date=refund.getRecordedAt().atZone(ZoneOffset.UTC).toLocalDate();
        String currency=order.getSalesCurrency();
        String fingerprint=fingerprint("ORDER_REFUND",refund.getId().toString(),order.getPublicId().toString(),date.toString(),
            value(refund.getAmount()),value(refund.getTaxAmount()),value(refund.getTipAmount()),refund.getMethod(),String.valueOf(currency),
            String.valueOf(order.isTaxConfigured()));
        process("ORDER_REFUND",refund.getId().toString(),"REFUND",currency,fingerprint,actor,
            ()->buildRefund(order,refund,date,currency));
    }

    @Transactional(readOnly=true)
    public List<SourcePostingView> sourcePostings() {
        return postings.findTop200ByOrderByLastAttemptAtDescCreatedAtDesc().stream().map(this::view).toList();
    }

    @Transactional(readOnly=true)
    public List<AttemptView> attempts(UUID postingId) {
        if(!postings.existsById(postingId))throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Source posting not found");
        return attempts.findAllByPosting_IdOrderByAttemptNumberAsc(postingId).stream()
            .map(a->new AttemptView(a.getAttemptNumber(),a.getOutcome(),a.getDetail(),a.getAttemptedAt(),a.getAttemptedBy())).toList();
    }

    @Transactional
    public SourcePostingView retry(UUID postingId,String actor) {
        LedgerSourcePosting posting=postings.findByIdForUpdate(postingId)
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Source posting not found"));
        if("POSTED".equals(posting.getStatus())||"EXCLUDED".equals(posting.getStatus()))return view(posting);
        if("ORDER_SALE".equals(posting.getSourceType())) {
            CafeOrder order=orders.findByPublicIdForUpdate(UUID.fromString(posting.getSourceReference()))
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Source order not found"));
            postOrderCompletion(order,actor);
        } else if("ORDER_REFUND".equals(posting.getSourceType())) {
            OrderRefund refund=refunds.findById(postingReference(posting))
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Source refund not found"));
            postRefund(refund.getOrder(),refund,actor);
        } else if("INVENTORY_COGS".equals(posting.getSourceType())) {
            CafeOrder order=orders.findByPublicIdForUpdate(UUID.fromString(posting.getSourceReference()))
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Source order not found"));
            postInventoryCosting(order,actor);
        } else if("SUPPLIER_PAYMENT".equals(posting.getSourceType())) {
            purchasingPostings.retrySupplierPayment(postingReference(posting),actor);
        } else if("SUPPLIER_INVOICE".equals(posting.getSourceType())) {
            purchasingPostings.retrySupplierInvoice(postingReference(posting),actor);
        } else if("SUPPLIER_CREDIT_NOTE".equals(posting.getSourceType())) {
            purchasingPostings.retrySupplierCreditNote(postingReference(posting),actor);
        } else if("EXPENSE_BILL".equals(posting.getSourceType())) {
            expensePostings.retryBill(postingReference(posting),actor);
        } else if("EXPENSE_PAYMENT".equals(posting.getSourceType())) {
            expensePostings.retryPayment(postingReference(posting),actor);
        } else if("INVENTORY_ADJUSTMENT".equals(posting.getSourceType())) {
            UUID requestId=postingReference(posting);
            InventoryValuationEvent event=valuationEvents.findByRequestId(requestId)
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Inventory valuation event not found"));
            inventoryAdjustments.postValuationEvent(event,actor);
        } else {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Unsupported source posting type");
        }
        return postings.findById(postingId).map(this::view).orElseThrow();
    }

    private UUID postingReference(LedgerSourcePosting posting) {
        try{return UUID.fromString(posting.getSourceReference());}
        catch(IllegalArgumentException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"Source reference is invalid",ex);}
    }

    private void process(String sourceType,String sourceReference,String eventType,String currency,String fingerprint,
            String actor,java.util.function.Supplier<BuildResult> builder) {
        LedgerSourcePosting posting=postings.findBySourceTypeAndSourceReferenceAndEventType(sourceType,sourceReference,eventType).orElse(null);
        if(posting!=null&&!posting.getPayloadFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The source transaction changed after its accounting event was recorded");
        if(posting!=null&&("POSTED".equals(posting.getStatus())||"EXCLUDED".equals(posting.getStatus())))return;
        if(posting==null)posting=postings.saveAndFlush(new LedgerSourcePosting(sourceType,sourceReference,eventType,currency,fingerprint,actor));

        BuildResult result=builder.get();
        if(result.detail()!=null) {
            recordAttempt(posting,result.outcome(),result.detail(),actor);
            return;
        }
        if(result.lines().isEmpty()) {
            recordAttempt(posting,"EXCLUDED","The completed source event has no monetary value to post.",actor);
            return;
        }
        BigDecimal debits=result.lines().stream().map(JournalLine::getDebitAmount).reduce(ZERO,BigDecimal::add);
        BigDecimal credits=result.lines().stream().map(JournalLine::getCreditAmount).reduce(ZERO,BigDecimal::add);
        if(debits.signum()<=0||debits.compareTo(credits)!=0) {
            recordAttempt(posting,"BLOCKED","The generated source journal did not balance; no journal was posted.",actor);
            return;
        }
        JournalEntry entry=new JournalEntry(result.effectiveDate(),result.currency(),result.description(),
            sourceType,sourceReference,posting.getId(),fingerprint,actor,result.lines());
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

    private BuildResult buildSale(CafeOrder order,LocalDate date,String currency) {
        if(!order.isTaxConfigured())return BuildResult.blocked("Tax is not assessed for this order. Configure tax for future orders; this historical order requires an explicit Manager accounting decision.");
        if(currency==null||!currency.matches("[A-Z]{3}"))return BuildResult.blocked("The order has no immutable sales currency snapshot.");
        if(order.getTaxRate()==null||order.getTaxPricingMode()==null)return BuildResult.blocked("The order tax snapshot is incomplete.");
        BigDecimal subtotal=money(order.getSubtotal()),discount=money(order.getDiscountTotal()),tax=money(order.getTaxAmount());
        BigDecimal tip=money(order.getTipAmount()),total=money(order.getTotal());
        BigDecimal preDiscountTax=ZERO;
        if("INCLUSIVE".equals(order.getTaxPricingMode())) {
            preDiscountTax=subtotal.multiply(order.getTaxRate()).divide(HUNDRED.add(order.getTaxRate()),2,RoundingMode.HALF_UP);
        } else if(!"EXCLUSIVE".equals(order.getTaxPricingMode())) {
            return BuildResult.blocked("The order has an unsupported tax pricing snapshot.");
        }
        BigDecimal grossRevenue=subtotal.subtract(preDiscountTax).setScale(2,RoundingMode.HALF_UP);
        BigDecimal netRevenue=total.subtract(tax).setScale(2,RoundingMode.HALF_UP);
        BigDecimal discountRevenue=grossRevenue.subtract(netRevenue).setScale(2,RoundingMode.HALF_UP);
        if(grossRevenue.signum()<0||discountRevenue.signum()<0||tax.signum()<0||tip.signum()<0)
            return BuildResult.blocked("The order's saved financial snapshot is inconsistent; no automatic journal was created.");

        List<JournalLine> lines=new ArrayList<>();
        if(grossRevenue.signum()>0) {
            Resolution revenue=resolve("SALES_REVENUE",date,currency);
            if(!revenue.ok())return BuildResult.blocked(revenue.detail());
            add(lines,revenue.account(),"Gross sales revenue",ZERO,grossRevenue);
        }
        if(discountRevenue.signum()>0) {
            Resolution discounts=resolve("SALES_DISCOUNTS",date,currency);
            if(!discounts.ok())return BuildResult.blocked(discounts.detail());
            add(lines,discounts.account(),"Sales discounts",discountRevenue,ZERO);
        }
        if(tax.signum()>0) {
            Resolution taxAccount=resolve("SALES_TAX_PAYABLE",date,currency);
            if(!taxAccount.ok())return BuildResult.blocked(taxAccount.detail());
            add(lines,taxAccount.account(),"Tax collected",ZERO,tax);
        }
        if(tip.signum()>0) {
            Resolution tips=resolve("TIPS_PAYABLE",date,currency);
            if(!tips.ok())return BuildResult.blocked(tips.detail());
            add(lines,tips.account(),"Tips payable",ZERO,tip);
        }
        if("PAID".equals(order.getPaymentStatus())) {
            if(order.getPaidAmount()==null||order.getPaymentMethod()==null)return BuildResult.blocked("The paid order has no complete tender snapshot.");
            String key=tenderKey(order.getPaymentMethod());
            if(key==null)return BuildResult.blocked("The order tender method is unsupported for accounting.");
            Resolution tender=resolve(key,date,currency);
            if(!tender.ok())return BuildResult.blocked(tender.detail());
            add(lines,tender.account(),"Collected "+order.getPaymentMethod()+" tender",money(order.getPaidAmount()),ZERO);
        } else if("UNPAID".equals(order.getPaymentStatus())) {
            if(total.signum()>0) {
                Resolution receivable=resolve("ACCOUNTS_RECEIVABLE",date,currency);
                if(!receivable.ok())return BuildResult.blocked(receivable.detail());
                add(lines,receivable.account(),"Unpaid completed order receivable",total,ZERO);
            }
        } else return BuildResult.blocked("The order payment status is not supported for accounting.");
        return BuildResult.ready(date,currency,"Sale completion for order "+order.getPublicId(),lines);
    }

    private BuildResult buildRefund(CafeOrder order,OrderRefund refund,LocalDate date,String currency) {
        if(!order.isTaxConfigured())return BuildResult.blocked("The original order has no assessed tax snapshot; this refund requires an explicit Manager accounting decision.");
        if(currency==null||!currency.matches("[A-Z]{3}"))return BuildResult.blocked("The original order has no immutable sales currency snapshot.");
        LedgerSourcePosting sale=postings.findBySourceTypeAndSourceReferenceAndEventType("ORDER_SALE",order.getPublicId().toString(),"COMPLETION").orElse(null);
        if(sale==null||!"POSTED".equals(sale.getStatus()))return BuildResult.blocked("The original sale journal is not posted. Resolve the sale posting before posting its refund.");
        BigDecimal amount=money(refund.getAmount()),tax=money(refund.getTaxAmount()),tip=money(refund.getTipAmount());
        BigDecimal salesRefund=amount.subtract(tax).subtract(tip).setScale(2,RoundingMode.HALF_UP);
        if(amount.signum()<=0||tax.signum()<0||tip.signum()<0||salesRefund.signum()<0)
            return BuildResult.blocked("The saved refund allocation is inconsistent; no automatic journal was created.");
        List<JournalLine> lines=new ArrayList<>();
        if(salesRefund.signum()>0) {
            Resolution sales=resolve("SALES_REFUNDS",date,currency);
            if(!sales.ok())return BuildResult.blocked(sales.detail());
            add(lines,sales.account(),"Sales refund",salesRefund,ZERO);
        }
        if(tax.signum()>0) {
            Resolution taxAccount=resolve("SALES_TAX_PAYABLE",date,currency);
            if(!taxAccount.ok())return BuildResult.blocked(taxAccount.detail());
            add(lines,taxAccount.account(),"Tax refunded",tax,ZERO);
        }
        if(tip.signum()>0) {
            Resolution tips=resolve("TIPS_PAYABLE",date,currency);
            if(!tips.ok())return BuildResult.blocked(tips.detail());
            add(lines,tips.account(),"Tips refunded",tip,ZERO);
        }
        String key=tenderKey(refund.getMethod());
        if(key==null)return BuildResult.blocked("The refund method is unsupported for accounting.");
        Resolution tender=resolve(key,date,currency);
        if(!tender.ok())return BuildResult.blocked(tender.detail());
        add(lines,tender.account(),"Refund paid by "+refund.getMethod(),ZERO,amount);
        return BuildResult.ready(date,currency,"Refund "+refund.getId()+" for order "+order.getPublicId(),lines);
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

    private String tenderKey(String method) {
        return switch(method==null?"":method) {
            case "CASH" -> "TENDER_CASH";
            case "CARD" -> "TENDER_CARD_CLEARING";
            case "OTHER" -> "TENDER_OTHER_CLEARING";
            default -> null;
        };
    }
    private void add(List<JournalLine> lines,LedgerAccount account,String description,BigDecimal debit,BigDecimal credit) {
        if(debit.signum()>0||credit.signum()>0)lines.add(new JournalLine(account,description,money(debit),money(credit)));
    }
    private BigDecimal money(BigDecimal value) {
        return value==null?ZERO:value.setScale(2,RoundingMode.HALF_UP);
    }
    private String value(BigDecimal value) {return value==null?"":value.stripTrailingZeros().toPlainString();}
    private String fingerprint(String... parts) {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            for(String part:parts) {
                byte[] bytes=part.getBytes(StandardCharsets.UTF_8);
                digest.update((byte)(bytes.length>>>24));digest.update((byte)(bytes.length>>>16));
                digest.update((byte)(bytes.length>>>8));digest.update((byte)bytes.length);digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch(Exception ex){throw new IllegalStateException(ex);}
    }
    private SourcePostingView view(LedgerSourcePosting p) {
        return new SourcePostingView(p.getId(),p.getSourceType(),p.getSourceReference(),p.getEventType(),p.getCurrency(),
            p.getStatus(),p.getJournalEntryId(),p.getPayloadFingerprint(),p.getDetail(),p.getAttemptCount(),
            p.getLastAttemptAt(),p.getLastAttemptBy(),p.getCreatedAt(),p.getCreatedBy());
    }

    private record Resolution(LedgerAccount account,String detail) {
        static Resolution ok(LedgerAccount account){return new Resolution(account,null);}
        static Resolution failed(String detail){return new Resolution(null,detail);}
        boolean ok(){return account!=null;}
    }
    private record BuildResult(LocalDate effectiveDate,String currency,String description,List<JournalLine> lines,String detail,String outcome) {
        static BuildResult blocked(String detail){return new BuildResult(null,null,null,List.of(),detail,"BLOCKED");}
        static BuildResult excluded(LocalDate date,String currency,String detail){return new BuildResult(date,currency,detail,List.of(),detail,"EXCLUDED");}
        static BuildResult ready(LocalDate date,String currency,String description,List<JournalLine> lines){return new BuildResult(date,currency,description,lines,null,null);}
    }
    public record SourcePostingView(UUID id,String sourceType,String sourceReference,String eventType,String currency,String status,
        UUID journalEntryId,String payloadFingerprint,String detail,int attemptCount,java.time.Instant lastAttemptAt,
        String lastAttemptBy,java.time.Instant createdAt,String createdBy){}
    public record AttemptView(int attemptNumber,String outcome,String detail,java.time.Instant attemptedAt,String attemptedBy){}
}
