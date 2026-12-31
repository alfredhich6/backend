package com.aicafe.purchasing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/purchasing")
public class SupplierPaymentController {
    private final SupplierPaymentService service;

    public SupplierPaymentController(SupplierPaymentService service) {
        this.service = service;
    }

    @GetMapping("/payments")
    public List<SupplierPaymentService.PaymentView> payments() {
        return service.list();
    }

    @PostMapping("/payments")
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierPaymentService.PaymentView record(@Valid @RequestBody PaymentRequest request, Authentication authentication) {
        return service.record(request, authentication.getName());
    }

    @GetMapping("/payables")
    public SupplierPaymentService.PayablesView payables(@RequestParam LocalDate asOf) {
        return service.payables(asOf);
    }

    public record PaymentRequest(
        @NotBlank @Size(max = 64) String requestKey,
        @NotNull LocalDate paymentDate,
        @NotBlank @Pattern(regexp = "CASH|BANK_TRANSFER|CARD|DIRECT_DEBIT|OTHER") String method,
        @Size(max = 120) String reference,
        @Size(max = 1000) String notes,
        @NotEmpty @Size(max = 100) List<@NotNull @Valid AllocationRequest> allocations
    ) {}

    public record AllocationRequest(
        @NotNull UUID supplierInvoiceId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount
    ) {}
}
