package com.aicafe.purchasing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/purchasing/credit-notes")
public class SupplierCreditNoteController {
    private final SupplierCreditNoteService service;

    public SupplierCreditNoteController(SupplierCreditNoteService service) {
        this.service = service;
    }

    @GetMapping
    public List<SupplierCreditNoteService.CreditNoteView> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public SupplierCreditNoteService.CreditNoteView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierCreditNoteService.CreditNoteView create(@Valid @RequestBody CreditNoteRequest request, Authentication auth) {
        return service.create(request, auth.getName());
    }

    @PutMapping("/{id}")
    public SupplierCreditNoteService.CreditNoteView update(@PathVariable UUID id, @Valid @RequestBody CreditNoteRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/record")
    public SupplierCreditNoteService.CreditNoteView record(@PathVariable UUID id, Authentication auth) {
        return service.record(id, auth.getName());
    }

    @PostMapping("/{id}/void")
    public SupplierCreditNoteService.CreditNoteView voidDraft(@PathVariable UUID id, @Valid @RequestBody VoidRequest request) {
        return service.voidDraft(id, request.reason());
    }

    public record CreditNoteRequest(
        @NotNull UUID supplierInvoiceId,
        @NotBlank @Size(max = 120) String creditNoteNumber,
        @NotNull LocalDate creditDate,
        @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal taxCreditAmount,
        @Size(max = 1000) String notes,
        @NotEmpty @Size(max = 100) List<@NotNull @Valid CreditNoteLineRequest> lines
    ) {}

    public record CreditNoteLineRequest(
        @NotNull UUID supplierInvoiceLineId,
        @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 6) BigDecimal creditedQuantity,
        @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal creditAmount
    ) {}

    public record VoidRequest(@NotBlank @Size(max = 500) String reason) {}
}
