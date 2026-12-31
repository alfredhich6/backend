package com.aicafe.orders;

import com.aicafe.inventory.InventoryRecipe;
import com.aicafe.inventory.InventoryRecipeRepository;
import com.aicafe.inventory.InventoryCostingSettingsRepository;
import com.aicafe.finance.TaxSettingsService;
import com.aicafe.menu.MenuItem;
import com.aicafe.menu.MenuItemRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUserRepository;
import com.aicafe.system.CafeProfileService;
import com.aicafe.tables.CafeTable;
import com.aicafe.tables.CafeTableRepository;
import com.aicafe.tables.CafeTableStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
 private final CafeOrderRepository orders;
 private final MenuItemRepository menuItems;
 private final CafeTableRepository tables;
 private final CafeProfileService profile;
 private final StaffUserRepository staffUsers;
 private final InventoryRecipeRepository recipes;
 private final TaxSettingsService taxSettings;
 private final InventoryCostingSettingsRepository costingSettings;

 public OrderController(CafeOrderRepository orders, MenuItemRepository menuItems,
        CafeTableRepository tables, CafeProfileService profile, StaffUserRepository staffUsers,
        InventoryRecipeRepository recipes, TaxSettingsService taxSettings,
        InventoryCostingSettingsRepository costingSettings) {
  this.orders=orders; this.menuItems=menuItems; this.tables=tables;
  this.profile=profile; this.staffUsers=staffUsers; this.recipes=recipes; this.taxSettings=taxSettings; this.costingSettings=costingSettings;
 }

 @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional
 public OrderResponse create(@Valid @RequestBody CreateOrderRequest request){
  boolean staff = isActiveStaff();
  costingSettings.lockCurrent();
  String salesCurrency = costingSettings.findById(1).map(settings -> settings.getBaseCurrency()).orElse(null);
  if (!staff && !profile.customerOrdersAllowed()) {
   throw new ResponseStatusException(HttpStatus.FORBIDDEN,
       "Customer ordering is currently disabled. Please place your order with a member of staff.");
  }
  BigDecimal total=BigDecimal.ZERO; List<ResolvedLine> resolved=new ArrayList<>();
  for(OrderLineRequest line:request.items()){
   MenuItem item=menuItems.findById(line.menuItemId()).filter(MenuItem::isAvailable)
    .filter(i->i.getCategory().isActive())
    .orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"One or more menu items are unavailable"));
   total=total.add(item.getPrice().multiply(BigDecimal.valueOf(line.quantity())));
   InventoryRecipe recipe = recipes.findTopByMenuItem_IdOrderByVersionDesc(item.getId()).orElse(null);
   resolved.add(new ResolvedLine(item,line.quantity(),recipe));
  }
  CafeTable selectedTable = null;
  if ("DINE_IN".equals(request.orderType())) {
   if (request.tableId() == null) {
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Please choose a table for dine-in orders");
   }
   selectedTable = tables.findById(request.tableId())
    .orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"Selected table does not exist"));
   if (selectedTable.getStatus() == CafeTableStatus.RESERVED
       || (!staff && selectedTable.getStatus() != CafeTableStatus.AVAILABLE)) {
    throw new ResponseStatusException(HttpStatus.CONFLICT,"That table is no longer available. Please choose another table.");
   }
  } else if (request.tableId() != null) {
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A table can only be selected for dine-in orders");
  }
  CafeOrder order=new CafeOrder(request.orderType(),request.customerName(),total);
  if (salesCurrency != null) order.snapshotSalesCurrency(salesCurrency);
  var tax = taxSettings.current();
  order.configureTax(tax.configured(), tax.name(), tax.rate(), tax.pricingMode());
  for(ResolvedLine line:resolved) order.addItem(new CafeOrderItem(line.item().getId(),line.item().getName(),line.item().getCategory().getId(),line.item().getCategory().getName(),line.quantity(),line.item().getPrice(),line.recipe()));
  if (selectedTable != null) {
   order.assignToTable(selectedTable.getId());
   if (selectedTable.getStatus() == CafeTableStatus.AVAILABLE) selectedTable.updateStatus(CafeTableStatus.OCCUPIED);
  }
  return response(orders.save(order));
 }

 private boolean isActiveStaff() {
  Authentication auth = SecurityContextHolder.getContext().getAuthentication();
  if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) return false;
  return staffUsers.findByUsernameIgnoreCase(auth.getName())
      .filter(user -> user.isActive()
          && (user.getRole() == StaffRole.STAFF || user.getRole() == StaffRole.MANAGER))
      .isPresent();
 }

 @GetMapping("/{publicId}") @Transactional(readOnly=true)
 public OrderResponse get(@PathVariable UUID publicId){
  CafeOrder order=orders.findByPublicId(publicId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Order not found"));
  return response(order);
 }
 private OrderResponse response(CafeOrder order){
  List<OrderItemResponse> lines=order.getItems().stream().map(i->new OrderItemResponse(i.getMenuItemId(),i.getItemName(),i.getQuantity(),i.getUnitPrice())).toList();
  return new OrderResponse(order.getPublicId(),order.getStatus(),order.getOrderType(),order.getCustomerName(),
      order.getSubtotal(),order.getDiscountTotal(),order.getTotal(),order.getSalesCurrency(),order.isTaxConfigured(),order.getTaxName(),order.getTaxRate(),order.getTaxPricingMode(),order.getTaxAmount(),order.getTipAmount(),order.getCreatedAt(),order.getUpdatedAt(),order.getTableId(),order.getPaymentStatus(),
      order.getPaymentMethod(),order.getPaidAmount(),order.getPaidAt(),lines);
 }
 private record ResolvedLine(MenuItem item,int quantity,InventoryRecipe recipe){}
 public record CreateOrderRequest(@NotBlank @Pattern(regexp="DINE_IN|TAKEAWAY|DELIVERY") String orderType,
   @Size(max=100) String customerName, UUID tableId,
   @NotEmpty @Size(max=30) List<@Valid OrderLineRequest> items){}
 public record OrderLineRequest(@NotNull UUID menuItemId,@Min(1) @Max(50) int quantity){}
 public record OrderItemResponse(UUID menuItemId,String name,int quantity,BigDecimal unitPrice){}
 public record OrderResponse(UUID id,String status,String orderType,String customerName,BigDecimal subtotal,BigDecimal discountTotal,BigDecimal total,String salesCurrency,
     boolean taxConfigured,String taxName,BigDecimal taxRate,String taxPricingMode,BigDecimal taxAmount,BigDecimal tipAmount,
     Instant createdAt,Instant updatedAt,UUID tableId,String paymentStatus,String paymentMethod,
     BigDecimal paidAmount,Instant paidAt,List<OrderItemResponse> items){}
}
