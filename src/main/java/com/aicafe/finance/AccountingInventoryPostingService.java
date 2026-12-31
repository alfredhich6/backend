package com.aicafe.finance;

import com.aicafe.inventory.InventoryValuationEvent;
import com.aicafe.inventory.InventoryValuationEventRepository;
import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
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
public class AccountingInventoryPostingService {
    private static final BigDecimal ZERO=BigDecimal.ZERO.setScale(2,RoundingMode.HALF_UP);
    private final LedgerSourcePostingRepository postings;
    private final LedgerSourcePostingAttemptRepository attempts;
    private final LedgerAccountMappingVersionRepository mappings;
    private final JournalEntryRepository journals;
    private final InventoryValuationEventRepository valuationEvents;
    private final CafeOrderRepository orders;

    public AccountingInventoryPostingService(LedgerSourcePostingRepository postings,
            LedgerSourcePostingAttemptRepository attempts,LedgerAccountMappingVersionRepository mappings,
            JournalEntryRepository journals,InventoryValuationEventRepository valuationEvents,CafeOrderRepository orders) {
        this.postings=postings;this.attempts=attempts;this.mappings=mappings;this.journals=journals;
        this.valuationEvents=valuationEvents;this.orders=orders;
    }

    @Transactional
    public void postValuationEvent(InventoryValuationEvent event,String actor) {
        String type=event.getEventType();
        if("SALE_ISSUE".equals(type)||"TRANSFER_IN".equals(type)||"TRANSFER_OUT".equals(type))return;
        LocalDate date=event.getRecordedAt().atZone(ZoneOffset.UTC).toLocalDate();
        String currency=event.getCurrency();
        String fingerprint=fingerprint(event.getRequestId()+"|"+type+"|"+event.getIngredient().getId()+"|"
            +event.getLocation().getId()+"|"+event.getQuantityDelta()+"|"+event.getValueDelta()+"|"+currency+"|"+date);
        process("INVENTORY_EVENT",event.getRequestId().toString(),"INVENTORY_VALUATION",currency,fingerprint,actor,
            ()->buildValuationEvent(event,date,currency));
    }

    @Transactional
    public void postOrderCogs(CafeOrder order,String actor) {
        if(!"COMPLETED".equals(order.getStatus()))return;
        String status=order.getInventoryCostingStatus();
        // A retryable pending inventory costing operation has not yet produced its final
        // valuation event set. Wait for the inventory retry workflow before creating a GL event.
        if("PENDING".equals(status)||"NOT_ASSESSED".equals(status))return;
        LocalDate date=order.getUpdatedAt().atZone(ZoneOffset.UTC).toLocalDate();
        String reference="Order "+order.getPublicId();
        List<InventoryValuationEvent> events=valuationEvents.findAllByReferenceAndEventTypeOrderByRecordedAtAsc(reference,"SALE_ISSUE");
        String currency=null;
        boolean mixedCurrency=false;
        boolean invalidIssueValue=false;
        BigDecimal actualCost=BigDecimal.ZERO.setScale(9,RoundingMode.HALF_UP);
        StringBuilder eventFingerprint=new StringBuilder(order.getPublicId().toString()).append('|').append(status);
        for(InventoryValuationEvent event:events) {
            eventFingerprint.append("|").append(event.getRequestId()).append("|").append(event.getCurrency()).append("|").append(event.getValueDelta().toPlainString());
            if(currency==null)currency=event.getCurrency();
            else if(!currency.equals(event.getCurrency())) {
                mixedCurrency=true;
                break;
            }
            if(event.getValueDelta().signum()>0)invalidIssueValue=true;
            actualCost=actualCost.add(event.getValueDelta().abs()).setScale(9,RoundingMode.HALF_UP);
            eventFingerprint.append('|').append(event.getRequestId()).append('|').append(event.getValueDelta().toPlainString());
        }
        if(currency==null)currency=order.getInventoryCogsCurrency();
        if(currency==null)currency=order.getSalesCurrency();
        String fp=fingerprint(eventFingerprint+"|"+currency);
        String finalCurrency=currency;
        BigDecimal finalActualCost=actualCost;
        boolean finalMixedCurrency=mixedCurrency;
        boolean finalInvalidIssueValue=invalidIssueValue;
        process("ORDER_COGS",order.getPublicId().toString(),"INVENTORY_COGS",currency,fp,actor,
            ()->buildOrderCogs(order,date,finalCurrency,events,finalActualCost,finalMixedCurrency,finalInvalidIssueValue));
    }

    @Transactional
    public void retry(LedgerSourcePosting posting,String actor) {
        if("INVENTORY_EVENT".equals(posting.getSourceType())) {
            UUID requestId=parse(posting.getSourceReference());
            InventoryValuationEvent event=valuationEvents.findByRequestId(requestId)
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Inventory valuation event not found"));
            postValuationEvent(event,actor);
        } else if("ORDER_COGS".equals(posting.getSourceType())) {
            CafeOrder order=orders.findByPublicIdForUpdate(parse(posting.getSourceReference()))
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Source order not found"));
            postOrderCogs(order,actor);
        } else throw new ResponseStatusException(HttpStatus.CONFLICT,"Unsupported inventory source posting type");
    }

    private BuildResult buildValuationEvent(InventoryValuationEvent event,LocalDate date,String currency) {
        String type=event.getEventType();
        if("OPENING_VALUATION".equals(type))
            return BuildResult.excluded("Opening inventory valuation is not auto-posted. Include the verified inventory asset in the Accounting opening balance batch to avoid double counting.");
        if("BASE_CURRENCY_REVALUATION".equals(type))
            return BuildResult.excluded("Inventory base-currency revaluation is not auto-posted until Finance and Inventory base-currency controls are aligned.");
        BigDecimal delta=event.getValueDelta();
        BigDecimal amount=delta.abs().setScale(2,RoundingMode.HALF_UP);
        if(amount.signum()==0)return BuildResult.excluded("The inventory valuation event has no value change at ledger currency precision.");
        List<JournalLine> lines=new ArrayList<>();
        if("RECEIPT_VALUATION".equals(type)) {
            if(delta.signum()<=0)return BuildResult.blocked("A priced receipt valuation must increase inventory value.");
            Resolution asset=resolve("INVENTORY_ASSET",date,currency);
            if(!asset.ok())return BuildResult.blocked(asset.detail());
            Resolution clearing=resolve("GOODS_RECEIVED_NOT_INVOICED",date,currency);
            if(!clearing.ok())return BuildResult.blocked(clearing.detail());
            add(lines,asset.account(),"Valued inventory receipt",amount,ZERO);
            add(lines,clearing.account(),"Goods received not invoiced",ZERO,amount);
            return BuildResult.ready(date,currency,"Inventory receipt valuation "+event.getRequestId(),lines,
                "Inventory Asset increased. The offset is Goods Received Not Invoiced; supplier invoice and payment settlement are separate.");
        }
        if("WASTE".equals(type)) {
            if(delta.signum()>=0)return BuildResult.blocked("A waste valuation event must reduce inventory value.");
            Resolution expense=resolve("INVENTORY_WASTE_EXPENSE",date,currency);
            if(!expense.ok())return BuildResult.blocked(expense.detail());
            Resolution asset=resolve("INVENTORY_ASSET",date,currency);
            if(!asset.ok())return BuildResult.blocked(asset.detail());
            add(lines,expense.account(),"Valued inventory waste",amount,ZERO);
            add(lines,asset.account(),"Inventory asset reduction for waste",ZERO,amount);
            return BuildResult.ready(date,currency,"Inventory waste valuation "+event.getRequestId(),lines,null);
        }
        if("COUNT_GAIN_VALUATION".equals(type)&&delta.signum()<=0)
            return BuildResult.blocked("A count-gain valuation must increase inventory value.");
        if("COUNT_ADJUSTMENT".equals(type)||"COUNT_GAIN_VALUATION".equals(type)) {
            Resolution asset=resolve("INVENTORY_ASSET",date,currency);
            if(!asset.ok())return BuildResult.blocked(asset.detail());
            if(delta.signum()<0) {
                Resolution expense=resolve("INVENTORY_ADJUSTMENT_EXPENSE",date,currency);
                if(!expense.ok())return BuildResult.blocked(expense.detail());
                add(lines,expense.account(),"Valued inventory count reduction",amount,ZERO);
                add(lines,asset.account(),"Inventory asset reduction from count",ZERO,amount);
            } else {
                Resolution gain=resolve("INVENTORY_ADJUSTMENT_GAIN",date,currency);
                if(!gain.ok())return BuildResult.blocked(gain.detail());
                add(lines,asset.account(),"Evidence-backed inventory count gain",amount,ZERO);
                add(lines,gain.account(),"Inventory count adjustment gain",ZERO,amount);
            }
            return BuildResult.ready(date,currency,"Inventory count valuation "+event.getRequestId(),lines,null);
        }
        return BuildResult.excluded("Inventory event type "+type+" has no automatic general-ledger posting rule.");
    }

    private BuildResult buildOrderCogs(CafeOrder order,LocalDate date,String currency,
            List<InventoryValuationEvent> events,BigDecimal actualCost,boolean mixedCurrency,boolean invalidIssueValue) {
        if(mixedCurrency)return BuildResult.blocked("Sale issue valuation events contain mixed currencies.");
        if(invalidIssueValue)return BuildResult.blocked("A sale issue valuation event has a positive inventory value delta; no automatic COGS journal was created.");
        if(currency==null||!currency.matches("[A-Z]{3}"))return BuildResult.blocked("Actual sale issue valuation has no base currency.");
        if(events.isEmpty()||actualCost.signum()<=0)
            return BuildResult.excluded("No actual valued stock issue exists for this order. Any estimated shortage cost is excluded from the ledger.");
        if(order.getInventoryCogsCurrency()!=null&&!currency.equals(order.getInventoryCogsCurrency()))
            return BuildResult.blocked("Order costing currency does not match the saved inventory valuation event currency.");
        BigDecimal amount=actualCost.setScale(2,RoundingMode.HALF_UP);
        if(amount.signum()<=0)return BuildResult.excluded("Actual stock issue value rounds to zero at ledger currency precision.");
        Resolution cogs=resolve("INGREDIENT_COGS",date,currency);
        if(!cogs.ok())return BuildResult.blocked(cogs.detail());
        Resolution asset=resolve("INVENTORY_ASSET",date,currency);
        if(!asset.ok())return BuildResult.blocked(asset.detail());
        List<JournalLine> lines=new ArrayList<>();
        add(lines,cogs.account(),"Actual valued ingredient COGS",amount,ZERO);
        add(lines,asset.account(),"Inventory asset consumed by completed order",ZERO,amount);
        String detail=null;
        BigDecimal reported=order.getInventoryCogsAmount();
        if(reported!=null&&order.getInventoryCogsCurrency()!=null&&currency.equals(order.getInventoryCogsCurrency())) {
            if(reported.compareTo(actualCost)<0)return BuildResult.blocked("Actual valued stock issue cost exceeds the saved order COGS snapshot; no journal was posted.");
            BigDecimal difference=reported.subtract(actualCost).setScale(2,RoundingMode.HALF_UP);
            if(difference.signum()>0)
                detail="Only actual valued stock issues ("+amount.toPlainString()+" "+currency+") were posted. The additional estimated shortage cost ("+difference.toPlainString()+" "+currency+") was not credited to Inventory Asset or posted to the financial ledger.";
            else if("PARTIALLY_COSTED".equals(order.getInventoryCostingStatus()))
                detail="Only actual valued stock issues were posted. Other unvalued quantities remain outside the financial ledger.";
        } else if("PARTIALLY_COSTED".equals(order.getInventoryCostingStatus())) {
            detail="Only actual valued stock issues were posted. Unvalued quantities and estimated shortage amounts remain outside the financial ledger.";
        }
        return BuildResult.ready(date,currency,"Actual ingredient COGS for order "+order.getPublicId(),lines,detail);
    }

    private void process(String sourceType,String sourceReference,String eventType,String currency,String fingerprint,
            String actor,java.util.function.Supplier<BuildResult> builder) {
        LedgerSourcePosting posting=postings.findBySourceTypeAndSourceReferenceAndEventType(sourceType,sourceReference,eventType).orElse(null);
        if(posting!=null&&!posting.getPayloadFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The inventory source event changed after its accounting record was created");
        if(posting!=null&&("POSTED".equals(posting.getStatus())||"EXCLUDED".equals(posting.getStatus())))return;
        if(posting==null)posting=postings.saveAndFlush(new LedgerSourcePosting(sourceType,sourceReference,eventType,currency,fingerprint,actor));
        BuildResult result=builder.get();
        if(result.outcome()!=null) {
            recordAttempt(posting,result.outcome(),result.detail(),actor);
            return;
        }
        if(result.lines().isEmpty()) {
            recordAttempt(posting,"EXCLUDED","No inventory value was available to post.",actor);
            return;
        }
        BigDecimal debits=result.lines().stream().map(JournalLine::getDebitAmount).reduce(ZERO,BigDecimal::add);
        BigDecimal credits=result.lines().stream().map(JournalLine::getCreditAmount).reduce(ZERO,BigDecimal::add);
        if(debits.signum()<=0||debits.compareTo(credits)!=0) {
            recordAttempt(posting,"BLOCKED","The generated inventory journal did not balance; no journal was posted.",actor);
            return;
        }
        JournalEntry entry=new JournalEntry(result.date(),result.currency(),result.description(),
            sourceType,sourceReference,posting.getId(),fingerprint,actor,result.lines());
        entry.post(actor);
        JournalEntry saved=journals.saveAndFlush(entry);
        posting.markPosted(saved.getId(),actor,result.detail());
        postings.saveAndFlush(posting);
        attempts.saveAndFlush(new LedgerSourcePostingAttempt(posting,posting.getAttemptCount(),"POSTED",result.detail(),actor));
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
    private void add(List<JournalLine> lines,LedgerAccount account,String description,BigDecimal debit,BigDecimal credit) {
        if(debit.signum()>0||credit.signum()>0)lines.add(new JournalLine(account,description,money(debit),money(credit)));
    }
    private BigDecimal money(BigDecimal value){return value==null?ZERO:value.setScale(2,RoundingMode.HALF_UP);}
    private String fingerprint(String value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }
    private UUID parse(String value) {
        try{return UUID.fromString(value);}
        catch(IllegalArgumentException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"Inventory source reference is invalid",ex);}
    }

    private record Resolution(LedgerAccount account,String detail) {
        static Resolution ok(LedgerAccount account){return new Resolution(account,null);}
        static Resolution failed(String detail){return new Resolution(null,detail);}
        boolean ok(){return account!=null;}
    }
    private record BuildResult(LocalDate date,String currency,String description,List<JournalLine> lines,String detail,String outcome) {
        static BuildResult blocked(String detail){return new BuildResult(null,null,null,List.of(),detail,"BLOCKED");}
        static BuildResult excluded(String detail){return new BuildResult(null,null,null,List.of(),detail,"EXCLUDED");}
        static BuildResult ready(LocalDate date,String currency,String description,List<JournalLine> lines,String detail){return new BuildResult(date,currency,description,lines,detail,null);}
    }
}
