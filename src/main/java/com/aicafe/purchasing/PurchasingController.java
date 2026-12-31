package com.aicafe.purchasing;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/staff/purchasing/orders")
public class PurchasingController {
 private final PurchasingService service;
 public PurchasingController(PurchasingService service){this.service=service;}
 @GetMapping public List<PurchasingService.PurchaseOrderView> list(){return service.list();}
 @GetMapping("/{id}") public PurchasingService.PurchaseOrderView get(@PathVariable UUID id){return service.get(id);}
 @PostMapping @ResponseStatus(HttpStatus.CREATED)
 public PurchasingService.PurchaseOrderView create(@Valid @RequestBody PurchaseOrderRequest r,Authentication a){return service.create(r,a.getName());}
 @PutMapping("/{id}") public PurchasingService.PurchaseOrderView update(@PathVariable UUID id,@Valid @RequestBody PurchaseOrderRequest r){return service.update(id,r);}
 @PostMapping("/{id}/submit") public PurchasingService.PurchaseOrderView submit(@PathVariable UUID id){return service.submit(id);}
 @PostMapping("/{id}/cancel") public PurchasingService.PurchaseOrderView cancel(@PathVariable UUID id,@Valid @RequestBody CancelRequest r){return service.cancel(id,r.reason());}
 @PutMapping("/{id}/lines/{lineId}/inventory-mapping")
 public PurchasingService.PurchaseOrderView mapInventoryLine(@PathVariable UUID id,@PathVariable UUID lineId,@Valid @RequestBody InventoryMappingRequest r){
  return service.mapInventoryLine(id,lineId,r.purchasePackId(),r.locationId());
 }
 @PostMapping("/{id}/receipts") @ResponseStatus(HttpStatus.CREATED)
 public PurchasingService.ReceiptView receive(@PathVariable UUID id,@Valid @RequestBody ReceiveRequest r,Authentication a){return service.receive(id,r,a.getName());}
 @GetMapping("/{id}/receipts") public List<PurchasingService.ReceiptView> receipts(@PathVariable UUID id){return service.receiptHistory(id);}
 @PostMapping("/{id}/receipts/{receiptId}/lines/{receiptLineId}/inventory-posting/retry")
 public PurchasingService.ReceiptView retryInventoryPosting(@PathVariable UUID id,@PathVariable UUID receiptId,
  @PathVariable UUID receiptLineId,@Valid @RequestBody InventoryPostingRetryRequest r,Authentication a){
  service.retryInventoryPosting(id,receiptId,receiptLineId,r.actualUnitPrice(),r.exchangeRateToBase(),r.exchangeRateDate(),r.exchangeRateSource(),a.getName());
  return service.receipt(id,receiptId);
 }
 public record PurchaseOrderRequest(@NotNull UUID supplierId,@NotNull LocalDate orderDate,LocalDate expectedDeliveryDate,
  @NotBlank @Pattern(regexp="[A-Z]{3}") String currency,@Size(max=1000) String notes,
  @NotEmpty @Size(max=100) List<@NotNull @Valid PurchaseOrderLineRequest> lines){}
 public record PurchaseOrderLineRequest(@NotBlank @Size(max=200) String description,
  @NotNull @DecimalMin("0.000001") @Digits(integer=12,fraction=6) BigDecimal quantity,
  @NotBlank @Size(max=30) String unit,@NotNull @DecimalMin("0.00") @Digits(integer=12,fraction=2) BigDecimal unitPrice){}
 public record CancelRequest(@NotBlank @Size(max=500) String reason){}
 public record InventoryMappingRequest(UUID purchasePackId,UUID locationId){}
 public record ReceiveRequest(@NotBlank @Size(min=8,max=100) String requestKey,Instant receivedAt,
  @Size(max=120) String reference,@Size(max=1000) String notes,
  @NotEmpty @Size(max=100) List<@NotNull @Valid ReceiveLineRequest> lines,
  @DecimalMin(value="0.000000000001") @Digits(integer=12,fraction=12) BigDecimal exchangeRateToBase,
  LocalDate exchangeRateDate,@Size(max=200) String exchangeRateSource){}
 public record InventoryPostingRetryRequest(@DecimalMin(value="0.000001") @Digits(integer=12,fraction=6) BigDecimal actualUnitPrice,
  @DecimalMin(value="0.000000000001") @Digits(integer=12,fraction=12) BigDecimal exchangeRateToBase,
  LocalDate exchangeRateDate,@Size(max=200) String exchangeRateSource){}
 public record ReceiveLineRequest(@NotNull UUID purchaseOrderLineId,
  @NotNull @DecimalMin("0.000001") @Digits(integer=12,fraction=6) BigDecimal quantity,
  @DecimalMin(value="0.000001") @Digits(integer=12,fraction=6) BigDecimal actualUnitPrice){}
}
