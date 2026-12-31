package com.aicafe.purchasing;
import com.aicafe.finance.Supplier;
import com.aicafe.finance.SupplierRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
@Service
public class PurchasingService {
 private final PurchaseOrderRepository orders;private final SupplierRepository suppliers;
 public PurchasingService(PurchaseOrderRepository orders,SupplierRepository suppliers){this.orders=orders;this.suppliers=suppliers;}
 @Transactional(readOnly=true) public List<PurchaseOrderView> list(){return orders.findTop200ByOrderByCreatedAtDesc().stream().map(this::view).toList();}
 @Transactional(readOnly=true) public PurchaseOrderView get(UUID id){return view(requireOrder(id));}
 @Transactional public PurchaseOrderView create(PurchasingController.PurchaseOrderRequest r,String actor){
  validateDates(r.orderDate(),r.expectedDeliveryDate());PurchaseOrder o=new PurchaseOrder(requireSupplier(r.supplierId()),r.orderDate(),r.expectedDeliveryDate(),r.currency(),r.notes(),actor);
  o.replaceLines(toLines(r.lines()));return view(orders.saveAndFlush(o));
 }
 @Transactional public PurchaseOrderView update(UUID id,PurchasingController.PurchaseOrderRequest r){
  PurchaseOrder o=requireOrder(id);if(!"DRAFT".equals(o.getStatus()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Only draft purchase orders can be edited");
  validateDates(r.orderDate(),r.expectedDeliveryDate());o.updateHeader(requireSupplier(r.supplierId()),r.orderDate(),r.expectedDeliveryDate(),r.currency(),r.notes());
  o.replaceLines(toLines(r.lines()));return view(orders.saveAndFlush(o));
 }
 @Transactional public PurchaseOrderView submit(UUID id){PurchaseOrder o=requireOrder(id);try{o.submit();}catch(IllegalStateException e){throw new ResponseStatusException(HttpStatus.CONFLICT,e.getMessage(),e);}return view(orders.saveAndFlush(o));}
 @Transactional public PurchaseOrderView cancel(UUID id,String reason){PurchaseOrder o=requireOrder(id);try{o.cancel(reason);}catch(IllegalStateException|IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.CONFLICT,e.getMessage(),e);}return view(orders.saveAndFlush(o));}
 private PurchaseOrder requireOrder(UUID id){return orders.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Purchase order not found"));}
 private Supplier requireSupplier(UUID id){return suppliers.findById(id).filter(Supplier::isActive).orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"Supplier does not exist or is inactive"));}
 private void validateDates(LocalDate date,LocalDate expected){if(expected!=null&&expected.isBefore(date))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Expected delivery date cannot be before the order date");}
 private List<PurchaseOrderLine> toLines(List<PurchasingController.PurchaseOrderLineRequest> ls){return ls.stream().map(l->new PurchaseOrderLine(l.description(),l.quantity(),l.unit(),l.unitPrice())).toList();}
 private PurchaseOrderView view(PurchaseOrder o){
  List<PurchaseOrderLineView> lines=o.getLines().stream().map(l->new PurchaseOrderLineView(l.getId(),l.getLineNumber(),l.getDescription(),l.getQuantity(),l.getUnit(),l.getUnitPrice(),l.getLineTotal())).toList();
  BigDecimal total=lines.stream().map(PurchaseOrderLineView::lineTotal).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(2,RoundingMode.HALF_UP);
  return new PurchaseOrderView(o.getId(),o.getSupplier().getId(),o.getSupplier().getName(),o.getOrderDate(),o.getExpectedDeliveryDate(),o.getCurrency(),o.getStatus(),o.getNotes(),o.getCreatedAt(),o.getUpdatedAt(),o.getCreatedBy(),o.getSubmittedAt(),o.getCancelledAt(),o.getCancellationReason(),total,lines);
 }
 public record PurchaseOrderLineView(UUID id,int lineNumber,String description,BigDecimal quantity,String unit,BigDecimal unitPrice,BigDecimal lineTotal){}
 public record PurchaseOrderView(UUID id,UUID supplierId,String supplierName,LocalDate orderDate,LocalDate expectedDeliveryDate,String currency,String status,String notes,java.time.Instant createdAt,java.time.Instant updatedAt,String createdBy,java.time.Instant submittedAt,java.time.Instant cancelledAt,String cancellationReason,BigDecimal totalAmount,List<PurchaseOrderLineView> lines){}
}
