package com.aicafe.finance;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountingLedgerService {
    private final LedgerAccountRepository accounts;
    private final JournalEntryRepository journals;
    private final LedgerAccountMappingVersionRepository mappings;
    public AccountingLedgerService(LedgerAccountRepository accounts,JournalEntryRepository journals,LedgerAccountMappingVersionRepository mappings){this.accounts=accounts;this.journals=journals;this.mappings=mappings;}

    @Transactional(readOnly=true)
    public List<LedgerAccount> accounts(){return accounts.findAllByOrderByAccountCodeAsc();}
    @Transactional
    public LedgerAccount createAccount(String code,String name,String type,String currency,String actor){
        String normal=switch(type){case "ASSET","EXPENSE"->"DEBIT";case "LIABILITY","EQUITY","REVENUE"->"CREDIT";default->throw bad("Unsupported account type");};
        if(accounts.findByAccountCodeIgnoreCase(code.trim()).isPresent())throw new ResponseStatusException(HttpStatus.CONFLICT,"Account code already exists");
        String c=currency==null||currency.isBlank()?null:currency.trim().toUpperCase();
        if(c!=null&&!c.matches("[A-Z]{3}"))throw bad("Currency must be a three-letter ISO code");
        try { return accounts.saveAndFlush(new LedgerAccount(code,name,type,normal,c,actor)); }
        catch(DataIntegrityViolationException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"Account code already exists",ex);}
    }
    @Transactional
    public LedgerAccount deactivateAccount(UUID id,String actor){
        LedgerAccount account=accounts.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Account not found"));
        if(mappings.existsCurrentMappingForAccount(id,java.time.LocalDate.now(java.time.ZoneOffset.UTC)))throw new ResponseStatusException(HttpStatus.CONFLICT,"An account used by a current source mapping cannot be deactivated; update the mapping first");
        try { account.deactivate(actor);return accounts.saveAndFlush(account); }
        catch(IllegalStateException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,ex.getMessage(),ex);}
    }
    @Transactional(readOnly=true)
    public List<JournalView> journals(LocalDate from,LocalDate to){
        if(from==null||to==null||to.isBefore(from)||to.isAfter(from.plusYears(5)))throw bad("Provide a valid date range of at most five years");
        return journals.findTop200ByEffectiveDateBetweenOrderByEffectiveDateDescCreatedAtDesc(from,to).stream().map(this::view).toList();
    }
    @Transactional(readOnly=true)
    public TrialBalanceView trialBalance(LocalDate requestedAsOfDate) {
        LocalDate asOfDate=requestedAsOfDate==null?LocalDate.now(java.time.ZoneOffset.UTC):requestedAsOfDate;
        java.util.Map<String,java.util.Map<UUID,TrialBalanceAccumulator>> byCurrency=new java.util.TreeMap<>();
        java.util.Map<String,Integer> journalCounts=new java.util.TreeMap<>();
        for(JournalEntry journal:journals.findAllByStatusAndEffectiveDateLessThanEqualOrderByEffectiveDateAsc("POSTED",asOfDate)) {
            journalCounts.merge(journal.getCurrency(),1,Integer::sum);
            java.util.Map<UUID,TrialBalanceAccumulator> accountsForCurrency=
                byCurrency.computeIfAbsent(journal.getCurrency(),ignored->new java.util.TreeMap<>(
                    java.util.Comparator.comparing((UUID id)->"")) );
            for(JournalLine line:journal.getLines()) {
                LedgerAccount account=line.getAccount();
                accountsForCurrency.computeIfAbsent(account.getId(),ignored->new TrialBalanceAccumulator(
                    account.getId(),account.getAccountCode(),account.getName(),account.getAccountType(),account.getNormalBalance()))
                    .add(line.getDebitAmount(),line.getCreditAmount());
            }
        }
        List<TrialBalanceCurrencyView> currencies=new java.util.ArrayList<>();
        for(var entry:byCurrency.entrySet()) {
            List<TrialBalanceAccountView> rows=entry.getValue().values().stream()
                .sorted(java.util.Comparator.comparing(TrialBalanceAccumulator::accountCode))
                .map(TrialBalanceAccumulator::view).toList();
            BigDecimal debit=rows.stream().map(TrialBalanceAccountView::debitBalance).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal credit=rows.stream().map(TrialBalanceAccountView::creditBalance).reduce(BigDecimal.ZERO,BigDecimal::add);
            currencies.add(new TrialBalanceCurrencyView(entry.getKey(),journalCounts.getOrDefault(entry.getKey(),0),
                rows,debit,credit,debit.subtract(credit),debit.compareTo(credit)==0));
        }
        return new TrialBalanceView(asOfDate,currencies,
            "Posted general-ledger journals only, through the selected effective date. Each currency is reported separately; drafts and unposted source events are excluded. This ledger trial balance does not certify that all operational sources are mapped or that statutory financial statements are complete.");
    }

    private static final class TrialBalanceAccumulator {
        private final UUID accountId;
        private final String accountCode,name,type,normalBalance;
        private BigDecimal debits=BigDecimal.ZERO,credits=BigDecimal.ZERO;
        private TrialBalanceAccumulator(UUID id,String code,String name,String type,String normal) {
            this.accountId=id;this.accountCode=code;this.name=name;this.type=type;this.normalBalance=normal;
        }
        private void add(BigDecimal debit,BigDecimal credit) {
            debits=debits.add(debit);credits=credits.add(credit);
        }
        private String accountCode(){return accountCode;}
        private TrialBalanceAccountView view() {
            BigDecimal net=debits.subtract(credits);
            return new TrialBalanceAccountView(accountId,accountCode,name,type,normalBalance,
                net.signum()>0?net:BigDecimal.ZERO,net.signum()<0?net.negate():BigDecimal.ZERO);
        }
    }

    public record TrialBalanceView(LocalDate asOfDate,List<TrialBalanceCurrencyView> currencies,String accountingBasis){}
    public record TrialBalanceCurrencyView(String currency,int postedJournalCount,List<TrialBalanceAccountView> accounts,
        BigDecimal totalDebitBalances,BigDecimal totalCreditBalances,BigDecimal difference,boolean balanced){}
    public record TrialBalanceAccountView(UUID accountId,String accountCode,String accountName,String accountType,
        String normalBalance,BigDecimal debitBalance,BigDecimal creditBalance){}

    @Transactional
    public JournalView createDraft(DraftRequest request,String actor){
        if(request==null||request.requestId()==null||request.effectiveDate()==null||request.description()==null||request.description().isBlank()||request.sourceType()==null||request.sourceType().isBlank()||request.currency()==null)throw bad("Journal date, currency, description, source type and request ID are required");
        if(request.description().length()>500||request.sourceType().length()>32||(request.sourceReference()!=null&&request.sourceReference().length()>120))throw bad("Journal description or source reference is too long");
        String currency=request.currency().trim().toUpperCase();
        if(!currency.matches("[A-Z]{3}"))throw bad("Currency must be a three-letter ISO code");
        if(request.lines()==null||request.lines().size()<2||request.lines().size()>100)throw bad("A journal requires between 2 and 100 lines");
        String fp=fingerprint(request.toString());
        var prior=journals.findByRequestId(request.requestId()).orElse(null);
        if(prior!=null){if(!prior.getRequestFingerprint().equals(fp))throw new ResponseStatusException(HttpStatus.CONFLICT,"Request ID was reused with different journal details");return view(prior);}
        List<JournalLine> lines=request.lines().stream().map(line->{
            if(line==null||line.accountId()==null)throw bad("Every journal line requires an account");
            if(line.description()!=null&&line.description().length()>300)throw bad("Journal line descriptions cannot exceed 300 characters");
            LedgerAccount account=accounts.findById(line.accountId()).orElseThrow(()->bad("Journal account not found"));
            if(!account.isActive())throw bad("Inactive accounts cannot receive new postings");
            if(account.getCurrency()!=null&&!account.getCurrency().equals(currency))throw bad("Journal currency does not match the account currency restriction");
            BigDecimal debit=money(line.debit()),credit=money(line.credit());
            if(debit.signum()<0||credit.signum()<0||((debit.signum()>0)==(credit.signum()>0)))throw bad("Each line must contain a positive debit or a positive credit, but not both");
            return new JournalLine(account,line.description(),debit,credit);
        }).toList();
        BigDecimal debits=lines.stream().map(JournalLine::getDebitAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal credits=lines.stream().map(JournalLine::getCreditAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(debits.signum()<=0||debits.compareTo(credits)!=0)throw bad("Journal debits and credits must be equal and greater than zero");
        JournalEntry entry=new JournalEntry(request.effectiveDate(),currency,request.description(),request.sourceType(),request.sourceReference(),request.requestId(),fp,actor,lines);
        try{return view(journals.saveAndFlush(entry));}
        catch(DataIntegrityViolationException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"Journal request or source conflicts with an existing record",ex);}
    }
    @Transactional
    public JournalView post(UUID id,String actor){
        JournalEntry entry=journals.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Journal not found"));
        if("POSTED".equals(entry.getStatus()))return view(entry);
        BigDecimal debits=BigDecimal.ZERO,credits=BigDecimal.ZERO;
        for(JournalLine line:entry.getLines()){
            LedgerAccount account=line.getAccount();
            if(!account.isActive())throw new ResponseStatusException(HttpStatus.CONFLICT,"A journal account was deactivated before posting");
            if(account.getCurrency()!=null&&!account.getCurrency().equals(entry.getCurrency()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Journal currency no longer matches an account restriction");
            debits=debits.add(line.getDebitAmount());credits=credits.add(line.getCreditAmount());
        }
        if(debits.signum()<=0||debits.compareTo(credits)!=0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Journal is no longer balanced");
        entry.post(actor);return view(journals.saveAndFlush(entry));
    }
    @Transactional
    public JournalView reverse(UUID id,UUID requestId,LocalDate effectiveDate,String reason,String actor){
        if(requestId==null||effectiveDate==null||reason==null||reason.isBlank())throw bad("Reversal request ID, effective date and reason are required");
        if(reason.length()>300)throw bad("Reversal reason is too long");
        JournalEntry original=journals.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Journal not found"));
        String fp=fingerprint(id+"|"+effectiveDate+"|"+reason);
        JournalEntry prior=journals.findByRequestId(requestId).orElse(null);
        if(prior!=null){if(!prior.getRequestFingerprint().equals(fp))throw new ResponseStatusException(HttpStatus.CONFLICT,"Request ID was reused with different reversal details");return view(prior);}
        if(!"POSTED".equals(original.getStatus())||original.getReversedById()!=null)throw new ResponseStatusException(HttpStatus.CONFLICT,"Only a posted, unreversed journal can be reversed");
        if(effectiveDate.isBefore(original.getEffectiveDate()))throw bad("Reversal effective date cannot be before the original journal date");
        if(reason==null||reason.isBlank())throw bad("A reversal reason is required");
        List<JournalLine> lines=original.getLines().stream().map(line->new JournalLine(line.getAccount(), "Reversal: "+(line.getDescription()==null?reason:line.getDescription()),line.getCreditAmount(),line.getDebitAmount())).toList();
        JournalEntry reversal=new JournalEntry(effectiveDate,original.getCurrency(),"Reversal of "+original.getId()+": "+reason.trim(),"REVERSAL",original.getId().toString(),requestId,fp,actor,lines);
        reversal.setReversalOfId(original.getId());reversal.post(actor);
        try {
            JournalEntry savedReversal=journals.saveAndFlush(reversal);
            original.markReversedBy(savedReversal.getId());
            journals.saveAndFlush(original);
            return view(savedReversal);
        } catch(DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"This journal entry has already been reversed or the request ID was reused",ex);
        }
    }
    private BigDecimal money(BigDecimal value){if(value==null)throw bad("Journal amounts are required");try{return value.setScale(2,java.math.RoundingMode.UNNECESSARY);}catch(ArithmeticException ex){throw bad("Journal amounts support two decimal places");}}
    private String fingerprint(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception ex){throw new IllegalStateException(ex);}}
    private ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private JournalView view(JournalEntry e){return new JournalView(e.getId(),e.getEffectiveDate(),e.getCurrency(),e.getDescription(),e.getStatus(),e.getSourceType(),e.getSourceReference(),e.getCreatedAt(),e.getCreatedBy(),e.getPostedAt(),e.getPostedBy(),e.getReversalOfId(),e.getReversedById(),e.getLines().stream().map(l->new LineView(l.getId(),l.getAccount().getId(),l.getAccount().getAccountCode(),l.getAccount().getName(),l.getDescription(),l.getDebitAmount(),l.getCreditAmount())).toList());}
    public record LineRequest(UUID accountId,String description,BigDecimal debit,BigDecimal credit){}
    public record DraftRequest(LocalDate effectiveDate,String currency,String description,String sourceType,String sourceReference,UUID requestId,List<LineRequest> lines){}
    public record LineView(UUID id,UUID accountId,String accountCode,String accountName,String description,BigDecimal debit,BigDecimal credit){}
    public record JournalView(UUID id,LocalDate effectiveDate,String currency,String description,String status,String sourceType,String sourceReference,java.time.Instant createdAt,String createdBy,java.time.Instant postedAt,String postedBy,UUID reversalOfId,UUID reversedById,List<LineView> lines){}
}
