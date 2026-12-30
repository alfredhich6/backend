package com.aicafe.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/inventory/valuation")
public class InventoryValuationController {
    private final InventoryValuationService service;
    public InventoryValuationController(InventoryValuationService service) { this.service = service; }

    @GetMapping("/settings")
    public InventoryValuationService.SettingsView settings() { return service.settings(); }

    @GetMapping("/balances")
    public List<InventoryValuationService.ValuationView> balances() { return service.balances(); }

    @GetMapping("/events")
    public List<InventoryValuationService.EventView> events(@RequestParam UUID ingredientId, @RequestParam UUID locationId) {
        return service.events(ingredientId, locationId);
    }

    @GetMapping("/currency-changes")
    public List<InventoryValuationService.CurrencyChangeView> currencyChanges() {
        return service.currencyChangeHistory();
    }

    @PostMapping("/base-currency")
    public InventoryValuationService.CurrencyChangeView changeBaseCurrency(@Valid @RequestBody CurrencyChangeRequest request,
            Authentication authentication) {
        return service.changeBaseCurrency(new InventoryValuationService.CurrencyChangeCommand(request.requestId(),
            request.expectedCurrentCurrency(), request.newCurrency(), request.exchangeRateToNewBase(),
            request.exchangeRateDate(), request.exchangeRateSource(), request.reason()), authentication.getName());
    }

    @PostMapping("/evidence-adjustment")
    public InventoryValuationService.ValuationView evidenceAdjustment(@Valid @RequestBody CostEvidenceRequest request,
            Authentication authentication) {
        return service.applyCostEvidence(new InventoryValuationService.CostEvidenceCommand(request.requestId(),
            request.ingredientId(), request.locationId(), request.expectedBaseCurrency(), request.confirmedOnHandQuantity(),
            request.sourceCurrency(), request.sourceAmount(), request.exchangeRateToBase(), request.exchangeRateDate(),
            request.exchangeRateSource(), request.reference(), request.reason()), authentication.getName());
    }

    @PostMapping("/opening")
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryValuationService.ValuationView opening(@Valid @RequestBody OpeningRequest request,
            Authentication authentication) {
        return service.open(new InventoryValuationService.OpeningCommand(request.requestId(), request.ingredientId(),
            request.locationId(), request.confirmedQuantity(), request.totalValue(), request.reference(), request.reason()),
            authentication.getName());
    }

    public record CurrencyChangeRequest(@NotNull UUID requestId,
        @NotBlank @Pattern(regexp="[A-Z]{3}") String expectedCurrentCurrency,
        @NotBlank @Pattern(regexp="[A-Z]{3}") String newCurrency,
        @NotNull @DecimalMin(value="0.000000000001") @Digits(integer=12, fraction=12) BigDecimal exchangeRateToNewBase,
        @NotNull java.time.LocalDate exchangeRateDate,
        @NotBlank @Size(max=200) String exchangeRateSource,
        @NotBlank @Size(max=500) String reason) {}

    public record CostEvidenceRequest(@NotNull UUID requestId, @NotNull UUID ingredientId, @NotNull UUID locationId,
        @NotBlank @Pattern(regexp="[A-Z]{3}") String expectedBaseCurrency,
        @NotNull @DecimalMin("0.0") @Digits(integer=9, fraction=9) BigDecimal confirmedOnHandQuantity,
        @NotBlank @Pattern(regexp="[A-Z]{3}") String sourceCurrency,
        @NotNull @DecimalMin("0.000000001") @Digits(integer=15, fraction=9) BigDecimal sourceAmount,
        @DecimalMin(value="0.000000000001") @Digits(integer=12, fraction=12) BigDecimal exchangeRateToBase,
        java.time.LocalDate exchangeRateDate, @Size(max=200) String exchangeRateSource,
        @Size(max=100) String reference, @NotBlank @Size(max=500) String reason) {}

    public record OpeningRequest(@NotNull UUID requestId, @NotNull UUID ingredientId, @NotNull UUID locationId,
        @NotNull @DecimalMin("0.0") @Digits(integer=9, fraction=9) BigDecimal confirmedQuantity,
        @NotNull @DecimalMin("0.0") @Digits(integer=15, fraction=9) BigDecimal totalValue,
        @Size(max=100) String reference, @NotBlank @Size(max=500) String reason) {}
}
