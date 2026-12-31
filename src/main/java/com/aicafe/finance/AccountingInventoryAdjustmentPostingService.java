package com.aicafe.finance;

import com.aicafe.inventory.InventoryValuationEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountingInventoryAdjustmentPostingService {
    private static final BigDecimal ZERO=BigDecimal.ZERO.setScale(2,RoundingMode.HALF_UP);
    private final LedgerSourcePostingRepository postings;
    private final LedgerSourcePostingAttemptRepository attempts;
    private final LedgerAccountMappingVersionRepository mappings;
    private final JournalEntryRepository journals;

    public AccountingInventoryAdjustmentPostingService(LedgerSourcePostingRepository postings,
            LedgerSourcePostingAttemptRepository attempts,LedgerAccountMappingVersionRepository mappings,
            JournalEntryRepository journals) {
        this.postings=postings;this.attempts=attempts;this.mappings=mappings;this.journals=journals;
    }

    @Transactional
    public void postValuationEvent(InventoryValuationEvent event,String actor) {
        if(event==null||event.getEventType()==null)return;
        String type=event.getEventType();
        if(!List.of("RECEIPT_VALUATION","WASTE","COUNT_ADJUSTMENT","COUNT_GAIN_VALUATION").contains(type))return;
        LocalDate effectiveDate=event.getRecordedAt().atZone(ZoneOffset.UTC).toLocalDate();
        String currency=event.getCurrency();
        String evidence=event.getRequestId()+"|"+type+"|"+event.getIngredient().getId()+"|"+event.getLocation().getId()
            +"|"+event.getQuantityDelta()+"|"+event.getValueDelta()+"|"+currency+"|"+event.getRecordedAt()+"|"+event.getReference();
        String fingerprint=fingerprint(evidence);
        process(event.getRequestId().toString(),type,currency,fingerprint,actor,
            ()->build(event,effectiveDate,currency));
    }

    private BuildResult build(InventoryValuationEvent event,LocalDate date,String currency) {
        if(currency==null||!currency.matches("[A-Z]{3}"))
            return BuildResult.blocked("The inventory valuation event has no valid three-letter base currency.");
        BigDecimal delta=event.getValueDelta();
        if(delta==null)return BuildResult.blocked("The inventory valuation event has no recorded value delta.");
        BigDecimal amount=delta.abs().setScale(2,RoundingMode.HALF_UP);
        if(amount.signum()==0)return BuildResult.excluded("The inventory valuation change rounds to zero at ledger currency precision.");
        List<JournalLine> lines=new ArrayList<>();
        String type=event.getEventType();
        if("RECEIPT_VALUATION".equals(type)) {
            if(delta.signum()<=0)return BuildResult.blocked("A priced receipt valuation must increase Inventory Asset.");
            Resolution asset=resolve("INVENTORY_ASSET",date,currency);
            if(!asset.ok())return BuildResult.blocked(asset.detail());
            Resolution clearing=resolve("INVENTORY_RECEIPT_CLEARING",date,currency);
            if(!clearing.ok())return BuildResult.blocked(clearing.detail());
            add(lines,asset.account(),"Valued inventory receipt",amount,ZERO);
            add(lines,clearing.account(),"Inventory receipt clearing",ZERO,amount);
        } else if("WASTE".equals(type)) {
            if(delta.signum()>=0)return BuildResult.blocked("A waste valuation must reduce Inventory Asset.");
            Resolution expense=resolve("INVENTORY_SHRINKAGE",date,currency);
            if(!expense.ok())return BuildResult.blocked(expense.detail());
            Resolution asset=resolve("INVENTORY_ASSET",date,currency);
            if(!asset.ok())return BuildResult.blocked(asset.detail());
            add(lines,expense.account(),"Valued inventory waste",amount,ZERO);
            add(lines,asset.account(),"Inventory asset reduction for waste",ZERO,amount);
        } else if("COUNT_ADJUSTMENT".equals(type)) {
            Resolution asset=resolve("INVENTORY_ASSET",date,currency);
            if(!asset.ok())return BuildResult.blocked(asset.detail());
            if(delta.signum()<0) {
                Resolution expense=resolve("INVENTORY_SHRINKAGE",date,currency);
                if(!expense.ok())return BuildResult.blocked(expense.detail());
                add(lines,expense.account(),"Valued inventory count reduction",amount,ZERO);
                add(lines,asset.account(),"Inventory asset reduction from count",ZERO,amount);
            } else {
                Resolution gain=resolve("INVENTORY_ADJUSTMENT_GAIN",date,currency);
                if(!gain.ok())return BuildResult.blocked(gain.detail());
                add(lines,asset.account(),"Valued inventory count gain",amount,ZERO);
                add(lines,gain.account(),"Inventory count adjustment gain",ZERO,amount);
            }
        } else if("COUNT_GAIN_VALUATION".equals(type)) {
            if(delta.signum()<=0)return BuildResult.blocked("An evidence-backed count gain must increase Inventory Asset.");
            Resolution asset=resolve("INVENTORY_ASSET",date,currency);
            if(!asset.ok())return BuildResult.blocked(asset.detail());
            Resolution gain=resolve("INVENTORY_ADJUSTMENT_GAIN",date,currency);
            if(!gain.ok())return BuildResult.blocked(gain.detail());
            add(lines,asset.account(),"Evidence-backed inventory count gain",amount,ZERO);
            add(lines,gain.account(),"Inventory adjustment gain",ZERO,amount);
        }
        String description="Inventory "+type.toLowerCase(java.util.Locale.ROOT).replace('_',' ')
            +" event "+event.getRequestId();
        return BuildResult.ready(date,currency,description,lines);
    }

    private void process(String sourceReference,String eventType,String currency,String fingerprint,String actor,
            java.util.function.Supplier<BuildResult> builder) {
        LedgerSourcePosting posting=postings.findBySourceTypeAndSourceReferenceAndEventType(
            "INVENTORY_ADJUSTMENT",sourceReference,eventType).orElse(null);
        if(posting!=null&&!posting.getPayloadFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The inventory valuation event changed after its accounting record was created");
        if(posting!=null&&("POSTED".equals(posting.getStatus())||"EXCLUDED".equals(posting.getStatus())))return;
        if(posting==null)posting=postings.saveAndFlush(new LedgerSourcePosting(
            "INVENTORY_ADJUSTMENT",sourceReference,eventType,currency,fingerprint,actor));
        BuildResult result=builder.get();
        if(result.outcome()!=null) {
            recordAttempt(posting,result.outcome(),result.detail(),actor);
            return;
        }
        if(result.lines().isEmpty()) {
            recordAttempt(posting,"EXCLUDED","No valued inventory amount was available to post.",actor);
            return;
        }
        BigDecimal debits=result.lines().stream().map(JournalLine::getDebitAmount).reduce(ZERO,BigDecimal::add);
        BigDecimal credits=result.lines().stream().map(JournalLine::getCreditAmount).reduce(ZERO,BigDecimal::add);
        if(debits.signum()<=0||debits.compareTo(credits)!=0) {
            recordAttempt(posting,"BLOCKED","The generated inventory journal did not balance; no journal was posted.",actor);
            return;
        }
        JournalEntry entry=new JournalEntry(result.date(),result.currency(),result.description(),
            "INVENTORY_ADJUSTMENT",sourceReference,posting.getId(),fingerprint,actor,result.lines());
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
    private void add(List<JournalLine> lines,LedgerAccount account,String description,BigDecimal debit,BigDecimal credit) {
        if(debit.signum()>0||credit.signum()>0)lines.add(new JournalLine(account,description,money(debit),money(credit)));
    }
    private BigDecimal money(BigDecimal value){return value==null?ZERO:value.setScale(2,RoundingMode.HALF_UP);}
    private String fingerprint(String value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }
    private record Resolution(LedgerAccount account,String detail) {
        static Resolution ok(LedgerAccount account){return new Resolution(account,null);}
        static Resolution failed(String detail){return new Resolution(null,detail);}
        boolean ok(){return account!=null;}
    }
    private record BuildResult(LocalDate date,String currency,String description,List<JournalLine> lines,String detail,String outcome) {
        static BuildResult blocked(String detail){return new BuildResult(null,null,null,List.of(),detail,"BLOCKED");}
        static BuildResult excluded(String detail){return new BuildResult(null,null,null,List.of(),detail,"EXCLUDED");}
        static BuildResult ready(LocalDate date,String currency,String description,List<JournalLine> lines){return new BuildResult(date,currency,description,lines,null,null);}
    }
}
