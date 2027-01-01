package com.aicafe.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.Authentication;

@RestController
@RequestMapping("/api/v1/staff/finance")
public class ExpenseBookkeepingController {
    private final ExpenseBookkeepingService service;
    private final ExpenseReportingService reporting;
    public ExpenseBookkeepingController(ExpenseBookkeepingService service, ExpenseReportingService reporting) {
        this.service = service; this.reporting = reporting;
    }

    @GetMapping("/suppliers")
    public List<ExpenseBookkeepingService.SupplierView> suppliers() { return service.suppliers(); }

    @PostMapping("/suppliers")
    @ResponseStatus(HttpStatus.CREATED)
    public ExpenseBookkeepingService.SupplierView createSupplier(@Valid @RequestBody SupplierRequest request) {
        try { return service.createSupplier(request); }
        catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A supplier with this name already exists", ex);
        }
    }

    @GetMapping("/expenses")
    public List<ExpenseBookkeepingService.ExpenseView> expenses() { return service.expenses(); }

    @GetMapping("/expense-report")
    public ExpenseReportingService.ExpenseReport expenseReport(@RequestParam LocalDate fromDate,
            @RequestParam LocalDate toDate, @RequestParam String timeZone) {
        return reporting.report(fromDate, toDate, timeZone);
    }

    @PostMapping("/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    public ExpenseBookkeepingService.ExpenseView createExpense(@Valid @RequestBody ExpenseRequest request,
                                                                 Authentication authentication) {
        return service.createExpense(request, authentication.getName());
    }

    @PostMapping("/expenses/{id}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    public ExpenseBookkeepingService.ExpenseView addPayment(@PathVariable UUID id,
        @Valid @RequestBody ExpensePaymentRequest request, Authentication authentication) {
        try { return service.addPayment(id, request, authentication.getName()); }
        catch (ObjectOptimisticLockingFailureException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "This bill was updated by another request; refresh and retry the payment", ex);
        }
    }

    public record SupplierRequest(@NotBlank @Size(max=120) String name,
        @Size(max=100) String contactName, @Email @Size(max=254) String email,
        @Size(max=40) String phone, @Size(max=300) String address,
        @Size(max=80) String taxIdentifier, @Size(max=1000) String notes) {}

    public record ExpenseRequest(UUID supplierId, @Size(max=100) String invoiceNumber,
        @NotBlank @Size(max=500) String description, @NotBlank @Size(max=60) String category,
        @NotNull LocalDate incurredDate, LocalDate dueDate,
        @NotBlank @Pattern(regexp="[A-Z]{3}") String currency,
        @NotNull @DecimalMin("0.00") @Digits(integer=10,fraction=2) BigDecimal netAmount,
        @NotNull @DecimalMin("0.00") @Digits(integer=10,fraction=2) BigDecimal taxAmount,
        @NotNull @DecimalMin("0.01") @Digits(integer=10,fraction=2) BigDecimal grossAmount,
        @Pattern(regexp="NONE|RECOVERABLE|NON_RECOVERABLE") String taxTreatment,
        boolean recurring) {}

    public record ExpensePaymentRequest(@NotNull @DecimalMin(value="0.01") @Digits(integer=10,fraction=2) BigDecimal amount,
        @NotBlank @Pattern(regexp="CASH|CARD|BANK_TRANSFER|OTHER") String method,
        @Size(max=120) String reference, @Size(max=500) String note) {}
}
