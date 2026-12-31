package com.aicafe.accounting;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/accounting")
public class GeneralLedgerController {
    private final GeneralLedgerService service;
    public GeneralLedgerController(GeneralLedgerService service) { this.service = service; }

    @GetMapping("/accounts")
    public List<GeneralLedgerService.AccountView> accounts() { return service.accounts(); }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public GeneralLedgerService.AccountView createAccount(@Valid @RequestBody AccountRequest request,
            Authentication authentication) {
        return service.createAccount(new GeneralLedgerService.AccountRequest(request.accountCode(), request.name(),
            request.description(), request.accountType()), authentication.getName());
    }

    @PutMapping("/accounts/{id}")
    public GeneralLedgerService.AccountView updateAccount(@PathVariable UUID id,
            @Valid @RequestBody AccountRequest request, Authentication authentication) {
        return service.updateAccount(id, new GeneralLedgerService.AccountRequest(request.accountCode(), request.name(),
            request.description(), request.accountType()), authentication.getName());
    }

    @PatchMapping("/accounts/{id}/active")
    public GeneralLedgerService.AccountView setAccountActive(@PathVariable UUID id,
            @Valid @RequestBody ActiveRequest request, Authentication authentication) {
        return service.setAccountActive(id, request.active(), authentication.getName());
    }

    @GetMapping("/journals")
    public List<GeneralLedgerService.JournalView> journals() { return service.journals(); }

    @PostMapping("/journals")
    @ResponseStatus(HttpStatus.CREATED)
    public GeneralLedgerService.JournalView postJournal(@Valid @RequestBody JournalRequest request,
            Authentication authentication) {
        return service.postJournal(new GeneralLedgerService.JournalRequest(request.requestKey(), request.entryDate(),
            request.currency(), request.description(), request.reason(), request.reference(),
            request.lines().stream().map(line -> new GeneralLedgerService.JournalLineRequest(line.accountId(),
                line.description(), line.debitAmount(), line.creditAmount())).toList()), authentication.getName());
    }

    @PostMapping("/journals/{id}/reverse")
    @ResponseStatus(HttpStatus.CREATED)
    public GeneralLedgerService.JournalView reverseJournal(@PathVariable UUID id,
            @Valid @RequestBody ReversalRequest request, Authentication authentication) {
        return service.reverseJournal(id, new GeneralLedgerService.ReversalRequest(request.requestKey(),
            request.reversalDate(), request.reason()), authentication.getName());
    }

    @GetMapping("/trial-balance")
    public GeneralLedgerService.TrialBalance trialBalance(@RequestParam LocalDate asOfDate) {
        return service.trialBalance(asOfDate);
    }

    public record AccountRequest(@NotBlank @Size(max=32) String accountCode,
        @NotBlank @Size(max=120) String name, @Size(max=500) String description,
        @NotNull GeneralLedgerServiceAccountType accountType) {}
    public enum GeneralLedgerServiceAccountType { ASSET, LIABILITY, EQUITY, REVENUE, COST_OF_SALES, EXPENSE }

    public record ActiveRequest(boolean active) {}
    public record JournalRequest(@NotBlank @Size(max=64) String requestKey, @NotNull LocalDate entryDate,
        @NotBlank @Pattern(regexp="[A-Z]{3}") String currency, @NotBlank @Size(max=500) String description,
        @NotBlank @Size(max=500) String reason, @Size(max=120) String reference,
        @NotEmpty @Size(min=2,max=100) List<@NotNull @Valid JournalLineRequest> lines) {}
    public record JournalLineRequest(@NotNull UUID accountId, @Size(max=300) String description,
        @NotNull @DecimalMin("0.00") @Digits(integer=16,fraction=2) BigDecimal debitAmount,
        @NotNull @DecimalMin("0.00") @Digits(integer=16,fraction=2) BigDecimal creditAmount) {}
    public record ReversalRequest(@NotBlank @Size(max=64) String requestKey, @NotNull LocalDate reversalDate,
        @NotBlank @Size(max=500) String reason) {}
}
