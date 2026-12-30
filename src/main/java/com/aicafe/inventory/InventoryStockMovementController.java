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
@RequestMapping("/api/v1/staff/inventory")
public class InventoryStockMovementController {
    private final InventoryStockMovementService service;
    public InventoryStockMovementController(InventoryStockMovementService service) { this.service = service; }

    @GetMapping("/balances")
    public List<InventoryStockMovementService.BalanceView> balances() { return service.balances(); }

    @GetMapping("/movements")
    public List<InventoryStockMovementService.MovementView> movements(
            @RequestParam(required=false) UUID ingredientId, @RequestParam(required=false) UUID locationId) {
        return service.recent(ingredientId, locationId);
    }

    @PostMapping("/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    public List<InventoryStockMovementService.MovementView> receive(@Valid @RequestBody ReceiptRequest request,
            Authentication authentication) {
        return service.receive(new InventoryStockMovementService.ReceiptCommand(request.requestId(), request.purchasePackId(),
            request.purchasePriceId(), request.locationId(), request.packCount(), request.reference(),
            request.exchangeRateToBase(), request.exchangeRateDate(), request.exchangeRateSource()), authentication.getName());
    }

    @PostMapping("/manual-receipts")
    @ResponseStatus(HttpStatus.CREATED)
    public List<InventoryStockMovementService.MovementView> manualReceive(@Valid @RequestBody ManualReceiptRequest request,
            Authentication authentication) {
        return service.manualReceive(new InventoryStockMovementService.ManualReceiptCommand(request.requestId(),
            request.ingredientId(), request.locationId(), request.quantityBase(), request.unitCostBase(),
            request.reference(), request.reason()), authentication.getName());
    }

    @PostMapping("/waste")
    @ResponseStatus(HttpStatus.CREATED)
    public List<InventoryStockMovementService.MovementView> waste(@Valid @RequestBody WasteRequest request,
            Authentication authentication) {
        return service.waste(new InventoryStockMovementService.WasteCommand(request.requestId(), request.ingredientId(),
            request.locationId(), request.quantityBase(), request.reason(), request.reference()), authentication.getName());
    }

    @PostMapping("/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public List<InventoryStockMovementService.MovementView> transfer(@Valid @RequestBody TransferRequest request,
            Authentication authentication) {
        return service.transfer(new InventoryStockMovementService.TransferCommand(request.requestId(), request.ingredientId(),
            request.sourceLocationId(), request.destinationLocationId(), request.quantityBase(), request.reason(),
            request.reference()), authentication.getName());
    }

    @PostMapping("/counts")
    @ResponseStatus(HttpStatus.CREATED)
    public List<InventoryStockMovementService.MovementView> count(@Valid @RequestBody CountRequest request,
            Authentication authentication) {
        return service.count(new InventoryStockMovementService.CountCommand(request.requestId(), request.ingredientId(),
            request.locationId(), request.countedQuantityBase(), request.reason()), authentication.getName());
    }

    public record ReceiptRequest(@NotNull UUID requestId, @NotNull UUID purchasePackId, UUID purchasePriceId,
        @NotNull UUID locationId, @NotNull @DecimalMin(value="0.000001") @Digits(integer=12,fraction=6) BigDecimal packCount,
        @Size(max=100) String reference,
        @DecimalMin(value="0.000000000001") @Digits(integer=12,fraction=12) BigDecimal exchangeRateToBase,
        java.time.LocalDate exchangeRateDate, @Size(max=200) String exchangeRateSource) {}
    public record ManualReceiptRequest(@NotNull UUID requestId, @NotNull UUID ingredientId, @NotNull UUID locationId,
        @NotNull @DecimalMin(value="0.000001") @Digits(integer=9,fraction=9) BigDecimal quantityBase,
        @DecimalMin(value="0.000000001") @Digits(integer=15,fraction=9) BigDecimal unitCostBase,
        @Size(max=100) String reference, @NotBlank @Size(max=500) String reason) {}
    public record WasteRequest(@NotNull UUID requestId, @NotNull UUID ingredientId, @NotNull UUID locationId,
        @NotNull @DecimalMin(value="0.000001") @Digits(integer=9,fraction=9) BigDecimal quantityBase,
        @NotBlank @Size(max=500) String reason, @Size(max=100) String reference) {}
    public record TransferRequest(@NotNull UUID requestId, @NotNull UUID ingredientId, @NotNull UUID sourceLocationId,
        @NotNull UUID destinationLocationId, @NotNull @DecimalMin(value="0.000001") @Digits(integer=9,fraction=9) BigDecimal quantityBase,
        @NotBlank @Size(max=500) String reason, @Size(max=100) String reference) {}
    public record CountRequest(@NotNull UUID requestId, @NotNull UUID ingredientId, @NotNull UUID locationId,
        @NotNull @DecimalMin(value="0.0") @Digits(integer=9,fraction=9) BigDecimal countedQuantityBase,
        @NotBlank @Size(max=500) String reason) {}
}
