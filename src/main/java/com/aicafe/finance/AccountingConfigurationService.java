package com.aicafe.finance;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountingConfigurationService {
    private static final Map<String,String> MAPPING_TYPES=Map.ofEntries(
        Map.entry("SALES_REVENUE","REVENUE"),
        Map.entry("SALES_DISCOUNTS","REVENUE"),
        Map.entry("SALES_REFUNDS","REVENUE"),
        Map.entry("SALES_TAX_PAYABLE","LIABILITY"),
        Map.entry("TIPS_PAYABLE","LIABILITY"),
        Map.entry("TENDER_CASH","ASSET"),
        Map.entry("TENDER_CARD_CLEARING","ASSET"),
        Map.entry("TENDER_OTHER_CLEARING","ASSET"),
        Map.entry("ACCOUNTS_RECEIVABLE","ASSET"),
        Map.entry("INVENTORY_ASSET","ASSET"),
        Map.entry("INGREDIENT_COGS","EXPENSE"),
        Map.entry("SUPPLIER_PAYABLE","LIABILITY"),
        Map.entry("SUPPLIER_CASH","ASSET"),
        Map.entry("EXPENSE_PAYABLE","LIABILITY"),
        Map.entry("OPERATING_EXPENSES","EXPENSE"),
        Map.entry("OPENING_BALANCE_EQUITY","EQUITY"),
        Map.entry("GOODS_RECEIVED_NOT_INVOICED","LIABILITY"),
        Map.entry("INVENTORY_WASTE_EXPENSE","EXPENSE"),
        Map.entry("INVENTORY_ADJUSTMENT_EXPENSE","EXPENSE"),
        Map.entry("INVENTORY_ADJUSTMENT_GAIN","REVENUE"),
        Map.entry("INVENTORY_REVALUATION_GAIN","REVENUE"),
        Map.entry("INVENTORY_REVALUATION_LOSS","EXPENSE")
    );
    private static final Map<String,String> MAPPING_DESCRIPTIONS=Map.ofEntries(
        Map.entry("SALES_REVENUE","Revenue recognized from completed orders."),
        Map.entry("SALES_DISCOUNTS","Contra-revenue account for discounts applied to sales."),
        Map.entry("SALES_REFUNDS","Contra-revenue account for sales refunds, excluding tax and tips."),
        Map.entry("SALES_TAX_PAYABLE","Tax collected and owed to tax authorities."),
        Map.entry("TIPS_PAYABLE","Tips collected for staff or distribution."),
        Map.entry("TENDER_CASH","Cash tender received at the café."),
        Map.entry("TENDER_CARD_CLEARING","External card-terminal collections awaiting reconciliation."),
        Map.entry("TENDER_OTHER_CLEARING","Other recorded tender collections."),
        Map.entry("ACCOUNTS_RECEIVABLE","Completed orders not yet paid."),
        Map.entry("INVENTORY_ASSET","Evidence-backed inventory asset valuation."),
        Map.entry("INGREDIENT_COGS","Actual ingredient cost of goods sold."),
        Map.entry("SUPPLIER_PAYABLE","Supplier invoice liabilities."),
        Map.entry("SUPPLIER_CASH","Cash or bank account used for supplier payments."),
        Map.entry("EXPENSE_PAYABLE","Outstanding expense bill liabilities."),
        Map.entry("OPERATING_EXPENSES","Operating expense bills, excluding ingredient COGS."),
        Map.entry("OPENING_BALANCE_EQUITY","Equity offset for opening balance entries."),
        Map.entry("GOODS_RECEIVED_NOT_INVOICED","Liability clearing account for valued inventory receipts before supplier invoice posting."),
        Map.entry("INVENTORY_WASTE_EXPENSE","Expense account for valued stock waste movements."),
        Map.entry("INVENTORY_ADJUSTMENT_EXPENSE","Expense account for valued inventory count reductions."),
        Map.entry("INVENTORY_ADJUSTMENT_GAIN","Revenue account for explicitly valued inventory count gains."),
        Map.entry("INVENTORY_REVALUATION_GAIN","Gain account for evidence-backed inventory revaluation increases."),
        Map.entry("INVENTORY_REVALUATION_LOSS","Expense account for evidence-backed inventory revaluation decreases.")
    );

    private final LedgerAccountRepository accounts;
    private final LedgerAccountMappingVersionRepository mappings;
    private final LedgerOpeningBalanceBatchRepository openingBatches;
    private final JournalEntryRepository journals;

    public AccountingConfigurationService(LedgerAccountRepository accounts,
            LedgerAccountMappingVersionRepository mappings,
            LedgerOpeningBalanceBatchRepository openingBatches,
            JournalEntryRepository journals) {
        this.accounts=accounts;this.mappings=mappings;this.openingBatches=openingBatches;this.journals=journals;
    }

    @Transactional(readOnly=true)
    public List<MappingKeyView> mappingKeys() {
        List<MappingKeyView> rows=new ArrayList<>();
        MAPPING_TYPES.forEach((key,type)->rows.add(new MappingKeyView(key,type,MAPPING_DESCRIPTIONS.get(key))));
        rows.sort(java.util.Comparator.comparing(MappingKeyView::mappingKey));
        return rows;
    }

    @Transactional(readOnly=true)
    public List<MappingView> mappingHistory() {
        return mappings.findAllByOrderByMappingKeyAscEffectiveFromDesc().stream().map(this::mappingView).toList();
    }

    @Transactional(readOnly=true)
    public List<MappingView> currentMappings(LocalDate asOf) {
        LocalDate date=asOf==null?LocalDate.now(ZoneOffset.UTC):asOf;
        Map<String,MappingView> current=new LinkedHashMap<>();
        for(MappingView version:mappingHistory()) {
            if(!version.effectiveFrom().isAfter(date))current.putIfAbsent(version.mappingKey(),version);
        }
        return List.copyOf(current.values());
    }

    @Transactional
    public MappingView createMapping(MappingRequest request,String actor) {
        if(request==null||request.requestId()==null||request.accountId()==null||request.effectiveFrom()==null
                ||request.mappingKey()==null||request.reason()==null||request.reason().isBlank())
            throw bad("Mapping key, account, effective date, reason and request ID are required");
        String key=request.mappingKey().trim().toUpperCase();
        if(!key.matches("[A-Z][A-Z0-9_]{2,63}"))throw bad("Mapping key format is invalid");
        String expected=MAPPING_TYPES.get(key);
        if(expected==null&&key.startsWith("EXPENSE_"))expected="EXPENSE";
        if(expected==null)throw bad("This accounting mapping key is not supported");
        if(request.reason().length()>300)throw bad("Mapping reason cannot exceed 300 characters");
        if(request.effectiveFrom().isBefore(LocalDate.now(ZoneOffset.UTC)))throw bad("Mapping changes cannot be backdated");
        String fp=fingerprint(request.toString());
        var prior=mappings.findByRequestId(request.requestId()).orElse(null);
        if(prior!=null) {
            if(!prior.getRequestFingerprint().equals(fp))throw conflict("Request ID was reused with different mapping details");
            return mappingView(prior);
        }
        LedgerAccount account=accounts.findById(request.accountId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Ledger account not found"));
        if(!account.isActive())throw bad("Inactive accounts cannot be mapped");
        if(!expected.equals(account.getAccountType()))throw bad("Mapping "+key+" requires an "+expected+" account");
        var latest=mappings.findFirstByMappingKeyOrderByEffectiveFromDesc(key).orElse(null);
        if(latest!=null&&!request.effectiveFrom().isAfter(latest.getEffectiveFrom()))
            throw conflict("A new mapping version must have a later effective date than the previous version");
        LedgerAccountMappingVersion version=new LedgerAccountMappingVersion(key,account,request.effectiveFrom(),
            request.reason(),request.requestId(),fp,actor);
        try{return mappingView(mappings.saveAndFlush(version));}
        catch(DataIntegrityViolationException ex){throw conflict("A mapping version already exists for this key and effective date");}
    }

    @Transactional(readOnly=true)
    public List<OpeningBalanceView> openingBalances() {
        return openingBatches.findAllByOrderByEffectiveDateDescCreatedAtDesc().stream().map(this::openingView).toList();
    }

    @Transactional
    public OpeningBalanceView createOpeningBalance(OpeningBalanceRequest request,String actor) {
        if(request==null||request.requestId()==null||request.effectiveDate()==null||request.currency()==null
                ||request.evidence()==null||request.evidence().isBlank())
            throw bad("Opening balance date, currency, evidence and request ID are required");
        String currency=request.currency().trim().toUpperCase();
        if(!currency.matches("[A-Z]{3}"))throw bad("Currency must be a three-letter ISO code");
        if(request.evidence().length()>500)throw bad("Opening balance evidence cannot exceed 500 characters");
        if(request.effectiveDate().isAfter(LocalDate.now(ZoneOffset.UTC)))throw bad("Opening balance effective date cannot be in the future");
        if(request.lines()==null||request.lines().isEmpty()||request.lines().size()>100)
            throw bad("Provide between 1 and 100 account balances");
        String fp=fingerprint(request.toString());
        var prior=openingBatches.findByRequestId(request.requestId()).orElse(null);
        if(prior!=null) {
            if(!prior.getRequestFingerprint().equals(fp))throw conflict("Request ID was reused with different opening balance details");
            return openingView(prior);
        }
        if(openingBatches.existsByCurrency(currency))throw conflict("An opening balance batch has already been recorded for "+currency);
        Set<UUID> seen=new HashSet<>();
        List<JournalLine> journalLines=new ArrayList<>();
        BigDecimal debits=BigDecimal.ZERO,credits=BigDecimal.ZERO;
        for(OpeningBalanceLineRequest line:request.lines()) {
            if(line==null||line.accountId()==null||!seen.add(line.accountId()))throw bad("Each opening balance account must be selected once");
            if(line.description()!=null&&line.description().length()>300)throw bad("Opening balance line descriptions cannot exceed 300 characters");
            LedgerAccount account=accounts.findById(line.accountId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Ledger account not found"));
            if(!account.isActive())throw bad("Inactive accounts cannot receive opening balances");
            if(account.getCurrency()!=null&&!account.getCurrency().equals(currency))throw bad("Opening balance currency does not match an account restriction");
            BigDecimal debit=money(line.debit()),credit=money(line.credit());
            if(debit.signum()<0||credit.signum()<0||((debit.signum()>0)==(credit.signum()>0)))
                throw bad("Each opening balance must contain a positive debit or credit amount, but not both");
            journalLines.add(new JournalLine(account,line.description(),debit,credit));
            debits=debits.add(debit);credits=credits.add(credit);
        }
        BigDecimal difference=debits.subtract(credits);
        if(difference.signum()!=0) {
            if(request.offsetAccountId()==null)throw bad("Opening balances must balance, or select an equity offset account");
            if(seen.contains(request.offsetAccountId()))throw bad("The equity offset account must be separate from the entered balance accounts");
            LedgerAccount offset=accounts.findById(request.offsetAccountId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Equity offset account not found"));
            if(!offset.isActive()||!"EQUITY".equals(offset.getAccountType()))throw bad("The offset account must be an active Equity account");
            if(offset.getCurrency()!=null&&!offset.getCurrency().equals(currency))throw bad("Opening balance currency does not match the equity offset account");
            journalLines.add(new JournalLine(offset,"Opening balance equity offset",
                difference.signum()<0?difference.abs():BigDecimal.ZERO,
                difference.signum()>0?difference.abs():BigDecimal.ZERO));
        }
        UUID batchId=UUID.randomUUID();
        JournalEntry entry=new JournalEntry(request.effectiveDate(),currency,"Opening balances — "+request.evidence().trim(),
            "OPENING_BALANCE",batchId.toString(),request.requestId(),fp,actor,journalLines);
        entry.post(actor);
        try {
            JournalEntry saved=journals.saveAndFlush(entry);
            LedgerOpeningBalanceBatch batch=new LedgerOpeningBalanceBatch(request.effectiveDate(),currency,
                request.evidence(),saved.getId(),request.requestId(),fp,actor);
            return openingView(openingBatches.saveAndFlush(batch));
        } catch(DataIntegrityViolationException ex) {
            throw conflict("An opening balance already exists for this currency or request");
        }
    }

    private MappingView mappingView(LedgerAccountMappingVersion v) {
        LedgerAccount a=v.getAccount();
        return new MappingView(v.getId(),v.getMappingKey(),a.getId(),a.getAccountCode(),a.getName(),a.getAccountType(),
            v.getEffectiveFrom(),v.getReason(),v.getCreatedAt(),v.getCreatedBy());
    }
    private OpeningBalanceView openingView(LedgerOpeningBalanceBatch b) {
        return new OpeningBalanceView(b.getId(),b.getEffectiveDate(),b.getCurrency(),b.getEvidence(),
            b.getJournalEntryId(),b.getCreatedAt(),b.getCreatedBy());
    }
    private BigDecimal money(BigDecimal value) {
        if(value==null)throw bad("Opening balance amounts are required");
        try{return value.setScale(2,java.math.RoundingMode.UNNECESSARY);}
        catch(ArithmeticException ex){throw bad("Opening balance amounts support two decimal places");}
    }
    private String fingerprint(String value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }
    private ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private ResponseStatusException conflict(String message){return new ResponseStatusException(HttpStatus.CONFLICT,message);}

    public record MappingKeyView(String mappingKey,String requiredAccountType,String description){}
    public record MappingRequest(String mappingKey,UUID accountId,LocalDate effectiveFrom,String reason,UUID requestId){}
    public record MappingView(UUID id,String mappingKey,UUID accountId,String accountCode,String accountName,String accountType,
        LocalDate effectiveFrom,String reason,java.time.Instant createdAt,String createdBy){}
    public record OpeningBalanceLineRequest(UUID accountId,String description,BigDecimal debit,BigDecimal credit){}
    public record OpeningBalanceRequest(LocalDate effectiveDate,String currency,String evidence,UUID requestId,
        UUID offsetAccountId,List<OpeningBalanceLineRequest> lines){}
    public record OpeningBalanceView(UUID id,LocalDate effectiveDate,String currency,String evidence,UUID journalEntryId,
        java.time.Instant createdAt,String createdBy){}
}
