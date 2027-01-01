package com.aicafe.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;

@RestController
@RequestMapping("/api/v1/staff/finance/accounting")
public class AccountingLedgerController {
    private final AccountingLedgerService service;
    private final AccountingConfigurationService configuration;
    private final AccountingSalesPostingService salesPosting;
    private final AccountingPayableReconciliationService payableReconciliation;
    private final PayableReconciliationHistoryService payableHistory;
    public AccountingLedgerController(AccountingLedgerService service,AccountingConfigurationService configuration,
            AccountingSalesPostingService salesPosting,AccountingPayableReconciliationService payableReconciliation,
            PayableReconciliationHistoryService payableHistory){
        this.service=service;this.configuration=configuration;this.salesPosting=salesPosting;
        this.payableReconciliation=payableReconciliation;this.payableHistory=payableHistory;
    }
    @GetMapping("/accounts") public List<LedgerAccount> accounts(){return service.accounts();}
    @PostMapping("/accounts") @ResponseStatus(HttpStatus.CREATED)
    public LedgerAccount createAccount(@Valid @RequestBody AccountRequest r,Authentication a){return service.createAccount(r.code(),r.name(),r.type(),r.currency(),a.getName());}
    @PostMapping("/accounts/{id}/deactivate")
    public LedgerAccount deactivate(@PathVariable UUID id,Authentication a){return service.deactivateAccount(id,a.getName());}
    @GetMapping("/trial-balance")
    public AccountingLedgerService.TrialBalanceView trialBalance(@RequestParam(required=false) LocalDate asOfDate){return service.trialBalance(asOfDate);}
    @GetMapping("/journals")
    public List<AccountingLedgerService.JournalView> journals(@RequestParam LocalDate fromDate,@RequestParam LocalDate toDate){return service.journals(fromDate,toDate);}
    @PostMapping("/journals") @ResponseStatus(HttpStatus.CREATED)
    public AccountingLedgerService.JournalView create(@Valid @RequestBody AccountingLedgerService.DraftRequest r,Authentication a){return service.createDraft(r,a.getName());}
    @PostMapping("/journals/{id}/post")
    public AccountingLedgerService.JournalView post(@PathVariable UUID id,Authentication a){return service.post(id,a.getName());}
    @PostMapping("/journals/{id}/reverse")
    public AccountingLedgerService.JournalView reverse(@PathVariable UUID id,@Valid @RequestBody ReversalRequest r,Authentication a){return service.reverse(id,r.requestId(),r.effectiveDate(),r.reason(),a.getName());}
    @GetMapping("/mapping-keys") public List<AccountingConfigurationService.MappingKeyView> mappingKeys(){return configuration.mappingKeys();}
    @GetMapping("/mappings") public List<AccountingConfigurationService.MappingView> mappings(){return configuration.mappingHistory();}
    @GetMapping("/mappings/current") public List<AccountingConfigurationService.MappingView> currentMappings(@RequestParam(required=false) LocalDate asOf){return configuration.currentMappings(asOf);}
    @PostMapping("/mappings") @ResponseStatus(HttpStatus.CREATED)
    public AccountingConfigurationService.MappingView createMapping(@Valid @RequestBody AccountingConfigurationService.MappingRequest r,Authentication a){return configuration.createMapping(r,a.getName());}
    @GetMapping("/opening-balances") public List<AccountingConfigurationService.OpeningBalanceView> openingBalances(){return configuration.openingBalances();}
    @PostMapping("/opening-balances") @ResponseStatus(HttpStatus.CREATED)
    public AccountingConfigurationService.OpeningBalanceView createOpeningBalance(@Valid @RequestBody AccountingConfigurationService.OpeningBalanceRequest r,Authentication a){return configuration.createOpeningBalance(r,a.getName());}
    @GetMapping("/payables/reconciliation")
    public AccountingPayableReconciliationService.ReconciliationView payableReconciliation(
            @RequestParam(required=false) LocalDate asOfDate){return payableReconciliation.reconcile(asOfDate);}
    @PostMapping("/payables/reconciliation/snapshots") @ResponseStatus(HttpStatus.CREATED)
    public PayableReconciliationHistoryService.SnapshotView capturePayableReconciliation(
            @RequestParam(required=false) LocalDate asOfDate, Authentication authentication) {
        return payableHistory.capture(asOfDate, authentication.getName());
    }
    @GetMapping("/payables/reconciliation/snapshots")
    public List<PayableReconciliationHistoryService.SnapshotSummary> payableReconciliationHistory() {
        return payableHistory.history();
    }
    @GetMapping("/payables/reconciliation/snapshots/{id}")
    public PayableReconciliationHistoryService.SnapshotView payableReconciliationSnapshot(@PathVariable UUID id) {
        return payableHistory.get(id);
    }
    @GetMapping("/source-postings") public List<AccountingSalesPostingService.SourcePostingView> sourcePostings(){return salesPosting.sourcePostings();}
    @GetMapping("/source-postings/{id}/attempts") public List<AccountingSalesPostingService.AttemptView> sourcePostingAttempts(@PathVariable UUID id){return salesPosting.attempts(id);}
    @PostMapping("/source-postings/{id}/retry") public AccountingSalesPostingService.SourcePostingView retrySourcePosting(@PathVariable UUID id,Authentication a){return salesPosting.retry(id,a.getName());}
    public record AccountRequest(@NotBlank @Pattern(regexp="[A-Za-z0-9._-]{2,32}") String code,@NotBlank @Size(max=120) String name,
        @NotBlank @Pattern(regexp="ASSET|LIABILITY|EQUITY|REVENUE|EXPENSE") String type,@Pattern(regexp="[A-Za-z]{3}") String currency){}
    public record ReversalRequest(@NotNull UUID requestId,@NotNull LocalDate effectiveDate,@NotBlank @Size(max=500) String reason){}
}
