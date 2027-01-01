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
@RequestMapping("/api/v1/staff/purchasing/invoices")
public class SupplierInvoiceController {
    private final SupplierInvoiceService service;

    public SupplierInvoiceController(SupplierInvoiceService service) {
        this.service = service;
    }

    @GetMapping
    public List<SupplierInvoiceService.InvoiceView> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public SupplierInvoiceService.InvoiceView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierInvoiceService.InvoiceView create(@Valid @RequestBody InvoiceRequest request, Authentication auth) {
        return service.create(request, auth.getName());
    }

    @PutMapping("/{id}")
    public SupplierInvoiceService.InvoiceView update(@PathVariable UUID id, @Valid @RequestBody InvoiceRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/record")
    public SupplierInvoiceService.InvoiceView record(@PathVariable UUID id, Authentication auth) {
        return service.record(id, auth.getName());
    }

    @PostMapping("/{id}/void")
    public SupplierInvoiceService.InvoiceView voidDraft(@PathVariable UUID id, @Valid @RequestBody VoidRequest request) {
        return service.voidDraft(id, request.reason());
    }

    public record InvoiceRequest(
        @NotNull UUID purchaseOrderId,
        @NotBlank @Size(max = 120) String invoiceNumber,
        @NotNull LocalDate invoiceDate,
        LocalDate dueDate,
        @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal taxAmount,
        String taxTreatment,
        @Size(max = 1000) String notes,
        @NotEmpty @Size(max = 100) List<@NotNull @Valid InvoiceLineRequest> lines
    ) {}

    public record InvoiceLineRequest(
        @NotNull UUID purchaseOrderLineId,
        @NotNull @DecimalMin("0.000001") @Digits(integer = 12, fraction = 6) BigDecimal quantity,
        @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal unitPrice
    ) {}

    public record VoidRequest(@NotBlank @Size(max = 500) String reason) {}
}
