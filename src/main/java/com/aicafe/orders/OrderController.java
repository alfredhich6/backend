package com.aicafe.orders;
import com.aicafe.menu.MenuItem;
import com.aicafe.menu.MenuItemRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@RestController @RequestMapping("/api/v1/orders")
public class OrderController {
 private final CafeOrderRepository orders; private final MenuItemRepository menuItems;
 public OrderController(CafeOrderRepository orders,MenuItemRepository menuItems){this.orders=orders;this.menuItems=menuItems;}
 @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional
 public OrderResponse create(@Valid @RequestBody CreateOrderRequest request){
  BigDecimal total=BigDecimal.ZERO; List<ResolvedLine> resolved=new ArrayList<>();
  for(OrderLineRequest line:request.items()){
   MenuItem item=menuItems.findById(line.menuItemId()).filter(MenuItem::isAvailable)
    .filter(i->i.getCategory().isActive())
    .orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"One or more menu items are unavailable"));
   total=total.add(item.getPrice().multiply(BigDecimal.valueOf(line.quantity())));
   resolved.add(new ResolvedLine(item,line.quantity()));
  }
  CafeOrder order=new CafeOrder(request.orderType(),request.customerName(),total);
  for(ResolvedLine line:resolved) order.addItem(new CafeOrderItem(line.item().getId(),line.item().getName(),line.quantity(),line.item().getPrice()));
  return response(orders.save(order));
 }
 @GetMapping("/{publicId}") @Transactional(readOnly=true)
 public OrderResponse get(@PathVariable UUID publicId){
  CafeOrder order=orders.findByPublicId(publicId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Order not found"));
  return response(order);
 }
 private OrderResponse response(CafeOrder order){
  List<OrderItemResponse> lines=order.getItems().stream().map(i->new OrderItemResponse(i.getMenuItemId(),i.getItemName(),i.getQuantity(),i.getUnitPrice())).toList();
  return new OrderResponse(order.getPublicId(),order.getStatus(),order.getOrderType(),order.getCustomerName(),order.getTotal(),order.getCreatedAt(),order.getUpdatedAt(),order.getTableId(),lines);
 }
 private record ResolvedLine(MenuItem item,int quantity){}
 public record CreateOrderRequest(@NotBlank @Pattern(regexp="DINE_IN|TAKEAWAY|DELIVERY") String orderType,
   @Size(max=100) String customerName,@NotEmpty @Size(max=30) List<@Valid OrderLineRequest> items){}
 public record OrderLineRequest(@NotNull UUID menuItemId,@Min(1) @Max(50) int quantity){}
 public record OrderItemResponse(UUID menuItemId,String name,int quantity,BigDecimal unitPrice){}
 public record OrderResponse(UUID id,String status,String orderType,String customerName,BigDecimal total,Instant createdAt,Instant updatedAt,UUID tableId,List<OrderItemResponse> items){}
}