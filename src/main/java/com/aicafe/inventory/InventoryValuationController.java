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

    @PostMapping("/opening")
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryValuationService.ValuationView opening(@Valid @RequestBody OpeningRequest request,
            Authentication authentication) {
        return service.open(new InventoryValuationService.OpeningCommand(request.requestId(), request.ingredientId(),
            request.locationId(), request.confirmedQuantity(), request.totalValue(), request.reference(), request.reason()),
            authentication.getName());
    }

    public record OpeningRequest(@NotNull UUID requestId, @NotNull UUID ingredientId, @NotNull UUID locationId,
        @NotNull @DecimalMin("0.0") @Digits(integer=9, fraction=9) BigDecimal confirmedQuantity,
        @NotNull @DecimalMin("0.0") @Digits(integer=15, fraction=9) BigDecimal totalValue,
        @Size(max=100) String reference, @NotBlank @Size(max=500) String reason) {}
}
