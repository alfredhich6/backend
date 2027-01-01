package com.aicafe.finance;

import com.aicafe.inventory.InventoryValuationEvent;
import com.aicafe.inventory.InventoryValuationEventRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
        String type=event.getEventType();
        if(!List.of("RECEIPT_VALUATION","WASTE","COUNT_ADJUSTMENT","COUNT_GAIN_VALUATION").contains(type))return;
        String sourceReference=event.getRequestId().toString();
        String currency=event.getCurrency();
        // The inventory event's request fingerprint is already an immutable digest of its
        // originating payload. Do not append raw BigDecimal.toString() values here: JDBC
        // drivers can return equivalent decimals with a different scale on a later retry.
        String fingerprint=hash(event.getRequestFingerprint()+"|"+type+"|"
            +event.getIngredient().getId()+"|"+event.getLocation().getId()+"|"+currency);
        process(sourceReference,type,currency,fingerprint,actor,()->build(event));
    }

    private BuildResult build(InventoryValuationEvent event) {
        LocalDate date=event.getRecordedAt().atZone(ZoneOffset.UTC).toLocalDate();
        String currency=event.getCurrency();
        if(currency==null||!currency.matches("[A-Z]{3}"))
            return BuildResult.blocked("The inventory valuation event has no valid base currency.");
        BigDecimal delta=event.getValueDelta();
        if(delta==null)return BuildResult.blocked("The inventory valuation event has no value delta.");
        BigDecimal amount=delta.abs().setScale(2,RoundingMode.HALF_UP);
        if(amount.signum()==0)
            return BuildResult.excluded("The inventory valuation change rounds to zero in the ledger currency; no journal was created.");
        String debitKey,creditKey,debitDescription,creditDescription;
        switch(event.getEventType()) {
            case "RECEIPT_VALUATION" -> {
                if(delta.signum()<=0)return BuildResult.blocked("A priced receipt must increase inventory value.");
                debitKey="INVENTORY_ASSET";creditKey="INVENTORY_RECEIPT_CLEARING";
                debitDescription="Inventory received: "+reference(event);
                creditDescription="Receipt clearing for "+reference(event);
            }
            case "WASTE","COUNT_ADJUSTMENT" -> {
                if(delta.signum()>=0)return BuildResult.blocked("A waste or count-reduction event must decrease inventory value.");
                debitKey="INVENTORY_SHRINKAGE";creditKey="INVENTORY_ASSET";
                debitDescription="Inventory shrinkage: "+reference(event);
                creditDescription="Inventory asset reduction: "+reference(event);
            }
            case "COUNT_GAIN_VALUATION" -> {
                if(delta.signum()<=0)return BuildResult.blocked("Evidence-backed count gain must increase inventory value.");
                debitKey="INVENTORY_ASSET";creditKey="INVENTORY_ADJUSTMENT_GAIN";
                debitDescription="Evidence-backed inventory gain: "+reference(event);
                creditDescription="Inventory adjustment gain: "+reference(event);
            }
            default -> { return BuildResult.excluded("This inventory valuation event does not change total ledger inventory value."); }
        }
        Resolution debit=resolve(debitKey,date,currency);
        if(!debit.ok())return BuildResult.blocked(debit.detail());
        Resolution credit=resolve(creditKey,date,currency);
        if(!credit.ok())return BuildResult.blocked(credit.detail());
        List<JournalLine> lines=new ArrayList<>();
        lines.add(new JournalLine(debit.account(),debitDescription,amount,ZERO));
        lines.add(new JournalLine(credit.account(),creditDescription,ZERO,amount));
        return BuildResult.ready(date,currency,"Inventory valuation event "+event.getEventType()+" · "+reference(event),lines);
    }

    private void process(String sourceReference,String eventType,String currency,String fingerprint,String actor,
            java.util.function.Supplier<BuildResult> builder) {
        LedgerSourcePosting posting=postings.findBySourceTypeAndSourceReferenceAndEventType(
            "INVENTORY_ADJUSTMENT",sourceReference,eventType).orElse(null);
        if(posting!=null&&!posting.getPayloadFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"The inventory valuation event changed after its accounting outcome was recorded");
        if(posting!=null&&("POSTED".equals(posting.getStatus())||"EXCLUDED".equals(posting.getStatus())))return;
        if(posting==null)posting=postings.saveAndFlush(new LedgerSourcePosting(
            "INVENTORY_ADJUSTMENT",sourceReference,eventType,currency,fingerprint,actor));
        BuildResult result=builder.get();
        if(result.detail()!=null) {
            recordAttempt(posting,result.outcome(),result.detail(),actor);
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

    private String reference(InventoryValuationEvent event) {
        String ref=event.getReference();
        return event.getIngredient().getName()+" at "+event.getLocation().getName()
            +(ref==null||ref.isBlank()?"":" · "+ref);
    }
    private String hash(String value) {
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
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
