package com.aicafe.inventory;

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
@RequestMapping("/api/v1/staff/inventory")
public class InventoryPurchasePricingController {
    private final InventoryPurchasePricingService service;
    public InventoryPurchasePricingController(InventoryPurchasePricingService service) { this.service = service; }

    @GetMapping("/purchase-packs")
    public List<InventoryPurchasePricingService.PackView> packs() { return service.packs(); }

    @PostMapping("/purchase-packs")
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryPurchasePricingService.PackView createPack(@Valid @RequestBody PackRequest request) {
        return service.createPack(request.ingredientId(), request.supplierId(), request.packLabel(),
            request.packQuantity(), request.packUnit());
    }

    @GetMapping("/purchase-packs/{id}/prices")
    public List<InventoryPurchasePricingService.PriceView> prices(@PathVariable UUID id) {
        return service.prices(id);
    }

    @PostMapping("/purchase-packs/{id}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryPurchasePricingService.PriceView recordPrice(@PathVariable UUID id,
        @Valid @RequestBody PriceRequest request, Authentication authentication) {
        return service.recordPrice(id, request.currency(), request.pricePerPack(), request.effectiveDate(),
            request.invoiceReference(), request.notes(), authentication.getName());
    }

    public record PackRequest(@NotNull UUID ingredientId, @NotNull UUID supplierId,
        @NotBlank @Size(max=120) String packLabel, @NotNull @DecimalMin(value="0.000001") @Digits(integer=12,fraction=6) BigDecimal packQuantity,
        @NotBlank @Pattern(regexp="(?i)G|KG|ML|L|EACH") String packUnit) {}
    public record PriceRequest(@NotBlank @Pattern(regexp="[A-Za-z]{3}") String currency,
        @NotNull @DecimalMin(value="0.0001") @Digits(integer=15,fraction=4) BigDecimal pricePerPack,
        @NotNull LocalDate effectiveDate, @Size(max=100) String invoiceReference, @Size(max=500) String notes) {}
}
