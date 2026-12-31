package com.aicafe.purchasing;

import com.aicafe.finance.Supplier;
import com.aicafe.finance.SupplierRepository;
import com.aicafe.inventory.IngredientPurchasePack;
import com.aicafe.inventory.IngredientPurchasePackRepository;
import com.aicafe.inventory.InventoryLocation;
import com.aicafe.inventory.InventoryLocationRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PurchasingService {
 private final PurchaseOrderRepository orders;
 private final SupplierRepository suppliers;
 private final PurchaseOrderReceiptRepository receipts;
 private final PurchaseOrderReceiptLineRepository receiptLines;
 private final IngredientPurchasePackRepository purchasePacks;
 private final InventoryLocationRepository inventoryLocations;
 private final PurchasingInventoryPostingService inventoryPosting;
 private final TransactionTemplate transactions;
 public PurchasingService(PurchaseOrderRepository orders, SupplierRepository suppliers,
   PurchaseOrderReceiptRepository receipts, PurchaseOrderReceiptLineRepository receiptLines,
   IngredientPurchasePackRepository purchasePacks, InventoryLocationRepository inventoryLocations,
   PurchasingInventoryPostingService inventoryPosting, PlatformTransactionManager transactionManager) {
  this.orders=orders; this.suppliers=suppliers; this.receipts=receipts; this.receiptLines=receiptLines;
  this.purchasePacks=purchasePacks; this.inventoryLocations=inventoryLocations; this.inventoryPosting=inventoryPosting;
  this.transactions=new TransactionTemplate(transactionManager);
 }
 @Transactional(readOnly=true) public List<PurchaseOrderView> list(){return orders.findTop200ByOrderByCreatedAtDesc().stream().map(this::view).toList();}
 @Transactional(readOnly=true) public PurchaseOrderView get(UUID id){return view(requireOrder(id));}
 @Transactional public PurchaseOrderView create(PurchasingController.PurchaseOrderRequest r,String actor){
  validateDates(r.orderDate(),r.expectedDeliveryDate());
  PurchaseOrder o=new PurchaseOrder(requireSupplier(r.supplierId()),r.orderDate(),r.expectedDeliveryDate(),r.currency(),r.notes(),actor);
  o.replaceLines(toLines(r.lines())); return view(orders.saveAndFlush(o));
 }
 @Transactional public PurchaseOrderView update(UUID id,PurchasingController.PurchaseOrderRequest r){
  PurchaseOrder o=requireOrder(id);
  if(!"DRAFT".equals(o.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT,"Only draft purchase orders can be edited");
  validateDates(r.orderDate(),r.expectedDeliveryDate());
  o.updateHeader(requireSupplier(r.supplierId()),r.orderDate(),r.expectedDeliveryDate(),r.currency(),r.notes());
  o.replaceLines(toLines(r.lines())); return view(orders.saveAndFlush(o));
 }
 @Transactional public PurchaseOrderView submit(UUID id){
  PurchaseOrder o=requireOrder(id); try{o.submit();}catch(IllegalStateException e){throw new ResponseStatusException(HttpStatus.CONFLICT,e.getMessage(),e);}
  return view(orders.saveAndFlush(o));
 }
 @Transactional public PurchaseOrderView cancel(UUID id,String reason){
  if(orders.acquireReceivingWriteLock(id)==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Purchase order not found");
  PurchaseOrder o=requireOrder(id);
  if("ORDERED".equals(o.getStatus()) && o.getLines().stream().anyMatch(line->receiptLines.receivedForOrderLine(line.getId()).signum()>0))
   throw new ResponseStatusException(HttpStatus.CONFLICT,"A purchase order with recorded deliveries cannot be cancelled; handle returns or credits separately");
  try{o.cancel(reason);}catch(IllegalStateException|IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.CONFLICT,e.getMessage(),e);}
  return view(orders.saveAndFlush(o));
 }
 @Transactional
 public PurchaseOrderView mapInventoryLine(UUID orderId, UUID lineId, UUID purchasePackId, UUID locationId) {
  PurchaseOrder order=requireOrder(orderId);
  if(!"DRAFT".equals(order.getStatus()) && !"ORDERED".equals(order.getStatus()))
   throw new ResponseStatusException(HttpStatus.CONFLICT,"Inventory mapping is available only for draft or submitted purchase orders");
  PurchaseOrderLine line=order.getLines().stream().filter(candidate->candidate.getId().equals(lineId)).findFirst()
   .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Purchase order line not found"));
  if(receiptLines.receivedForOrderLine(lineId).signum()>0)
   throw new ResponseStatusException(HttpStatus.CONFLICT,"Inventory mapping cannot be changed after a delivery has been recorded");
  if(purchasePackId==null && locationId==null) {
   line.setInventoryMapping(null,null);
   return view(orders.saveAndFlush(order));
  }
  if(purchasePackId==null || locationId==null)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose both an inventory purchase pack and a stock location");
  IngredientPurchasePack pack=purchasePacks.findById(purchasePackId)
   .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Inventory purchase pack not found"));
  if(!pack.isActive() || !pack.getSupplier().isActive() || !pack.getIngredient().isActive())
   throw new ResponseStatusException(HttpStatus.CONFLICT,"The inventory purchase pack, supplier or ingredient is inactive");
  if(!pack.getSupplier().getId().equals(order.getSupplier().getId()))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The inventory purchase pack must belong to the purchase order supplier");
  if(!line.getUnit().trim().equalsIgnoreCase(pack.getPackUnit()))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The purchase-order line unit must exactly match the inventory pack unit before it can be linked");
  InventoryLocation location=inventoryLocations.findById(locationId)
   .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Inventory stock location not found"));
  if(!location.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Inventory stock location is inactive");
  line.setInventoryMapping(pack,location);
  return view(orders.saveAndFlush(order));
 }
 public ReceiptView receive(UUID orderId, PurchasingController.ReceiveRequest request, String actor) {
  ReceiptView recorded=transactions.execute(status -> recordReceipt(orderId,request,actor));
  if(recorded==null) throw new IllegalStateException("Supplier delivery receipt could not be recorded");
  for(ReceiptLineView line:recorded.lines()) {
   if(!"PENDING".equals(line.inventoryPostingStatus()) && !"FAILED".equals(line.inventoryPostingStatus())) continue;
   try {
    inventoryPosting.postLine(line.id(),request.exchangeRateToBase(),request.exchangeRateDate(),
     request.exchangeRateSource(),actor);
   } catch(RuntimeException failure) {
    try { inventoryPosting.markFailed(line.id(),failure.getMessage()); }
    catch(RuntimeException ignored) { /* The immutable receipt remains saved; a pending status can be reconciled later. */ }
   }
  }
  return transactions.execute(status -> receipt(orderId,recorded.id()));
 }

 private ReceiptView recordReceipt(UUID orderId, PurchasingController.ReceiveRequest request, String actor) {
  if(orders.acquireReceivingWriteLock(orderId)==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Purchase order not found");
  PurchaseOrder order=requireOrder(orderId);
  String hash=receiptHash(orderId,request);
  var prior=receipts.findByRequestKey(request.requestKey());
  if(prior.isPresent()) {
   if(!prior.get().getRequestHash().equals(hash)) throw new ResponseStatusException(HttpStatus.CONFLICT,"This request key was already used for a different receipt");
   return receiptView(prior.get());
  }
  if(!"ORDERED".equals(order.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT,"Only submitted purchase orders can receive deliveries");
  Instant receivedAt=request.receivedAt()==null?Instant.now():request.receivedAt();
  if(receivedAt.isAfter(Instant.now().plusSeconds(300))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Received date cannot be in the future");
  if(request.lines()==null||request.lines().isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Add at least one delivered order line");
  var orderLines=order.getLines();
  var receipt=new PurchaseOrderReceipt(order,request.requestKey(),hash,receivedAt,request.reference(),request.notes(),actor);
  java.util.Set<UUID> seen=new java.util.HashSet<>();
  for(var item:request.lines()) {
   if(!seen.add(item.purchaseOrderLineId())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A purchase order line can appear only once per receipt");
   PurchaseOrderLine line=orderLines.stream().filter(candidate->candidate.getId().equals(item.purchaseOrderLineId())).findFirst()
     .orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"Receipt line does not belong to this purchase order"));
   BigDecimal already=receiptLines.receivedForOrderLine(line.getId());
   BigDecimal outstanding=line.getQuantity().subtract(already);
   if(item.quantity().compareTo(outstanding)>0) throw new ResponseStatusException(HttpStatus.CONFLICT,"Delivered quantity exceeds outstanding quantity for: "+line.getDescription());
   receipt.addLine(new PurchaseOrderReceiptLine(line,item.quantity(),item.actualUnitPrice()));
  }
  return receiptView(receipts.saveAndFlush(receipt));
 }
 @Transactional(readOnly=true)
 public List<ReceiptView> receiptHistory(UUID orderId) {
  requireOrder(orderId);
  return receipts.findByPurchaseOrderIdOrderByReceivedAtDesc(orderId).stream().map(this::receiptView).toList();
 }
 public void retryInventoryPosting(UUID orderId, UUID receiptId, UUID receiptLineId,
   BigDecimal actualUnitPrice, BigDecimal exchangeRateToBase, LocalDate exchangeRateDate, String exchangeRateSource, String actor) {
  inventoryPosting.retryLine(orderId,receiptId,receiptLineId,actualUnitPrice,exchangeRateToBase,exchangeRateDate,exchangeRateSource,actor);
 }
 @Transactional(readOnly=true)
 public ReceiptView receipt(UUID orderId, UUID receiptId) {
  requireOrder(orderId);
  PurchaseOrderReceipt receipt=receipts.findById(receiptId)
   .filter(item -> item.getPurchaseOrder().getId().equals(orderId))
   .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Delivery receipt not found"));
  return receiptView(receipt);
 }
 private String receiptHash(UUID orderId,PurchasingController.ReceiveRequest request) {
  try {
   StringBuilder value=new StringBuilder(orderId.toString()).append('|').append(request.receivedAt()).append('|')
    .append(request.reference()).append('|').append(request.notes()).append('|')
    .append(request.exchangeRateToBase()).append('|').append(request.exchangeRateDate()).append('|').append(request.exchangeRateSource());
   request.lines().stream().sorted(java.util.Comparator.comparing(l->l.purchaseOrderLineId().toString()))
    .forEach(l->value.append('|').append(l.purchaseOrderLineId()).append(':').append(l.quantity().stripTrailingZeros().toPlainString())
      .append(':').append(l.actualUnitPrice()==null?"NO_ACTUAL_COST":l.actualUnitPrice().stripTrailingZeros().toPlainString()));
   return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toString().getBytes(StandardCharsets.UTF_8)));
  } catch(Exception e) { throw new IllegalStateException("Could not fingerprint receipt request",e); }
 }
 private PurchaseOrder requireOrder(UUID id){return orders.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Purchase order not found"));}
 private Supplier requireSupplier(UUID id){return suppliers.findById(id).filter(Supplier::isActive).orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"Supplier does not exist or is inactive"));}
 private void validateDates(LocalDate date,LocalDate expected){if(expected!=null&&expected.isBefore(date))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Expected delivery date cannot be before the order date");}
 private List<PurchaseOrderLine> toLines(List<PurchasingController.PurchaseOrderLineRequest> ls){return ls.stream().map(l->new PurchaseOrderLine(l.description(),l.quantity(),l.unit(),l.unitPrice())).toList();}
 private PurchaseOrderView view(PurchaseOrder o){
  List<PurchaseOrderLineView> lines=o.getLines().stream().map(l->{
   BigDecimal received=receiptLines.receivedForOrderLine(l.getId());
   BigDecimal outstanding=l.getQuantity().subtract(received).max(BigDecimal.ZERO);
   IngredientPurchasePack pack=l.getInventoryPurchasePack(); InventoryLocation location=l.getInventoryLocation();
   return new PurchaseOrderLineView(l.getId(),l.getLineNumber(),l.getDescription(),l.getQuantity(),l.getUnit(),l.getUnitPrice(),l.getLineTotal(),received,outstanding,
    pack==null?null:pack.getId(),pack==null?null:pack.getPackLabel(),pack==null?null:pack.getIngredient().getId(),pack==null?null:pack.getIngredient().getName(),
    pack==null?null:pack.getIngredient().getBaseUnit(),location==null?null:location.getId(),location==null?null:location.getName());
  }).toList();
  BigDecimal total=lines.stream().map(PurchaseOrderLineView::lineTotal).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(2,RoundingMode.HALF_UP);
  boolean anyReceived=lines.stream().anyMatch(line->line.receivedQuantity().signum()>0);
  boolean allReceived=lines.stream().allMatch(line->line.outstandingQuantity().signum()==0);
  String receivingStatus=!anyReceived?"NOT_RECEIVED":allReceived?"RECEIVED":"PARTIALLY_RECEIVED";
  return new PurchaseOrderView(o.getId(),o.getSupplier().getId(),o.getSupplier().getName(),o.getOrderDate(),o.getExpectedDeliveryDate(),o.getCurrency(),o.getStatus(),receivingStatus,o.getNotes(),o.getCreatedAt(),o.getUpdatedAt(),o.getCreatedBy(),o.getSubmittedAt(),o.getCancelledAt(),o.getCancellationReason(),total,lines);
 }
 private ReceiptView receiptView(PurchaseOrderReceipt receipt){
  List<ReceiptLineView> lines=receipt.getLines().stream().map(l->new ReceiptLineView(l.getId(),
   l.getPurchaseOrderLine().getId(),l.getPurchaseOrderLine().getDescription(),l.getPurchaseOrderLine().getUnit(),
   l.getReceivedQuantity(),l.getActualUnitPrice(),l.getInventoryPostingStatus(),l.getInventoryPostingNote(),
   l.getInventoryPostedQuantityBase(),l.getInventoryBaseCurrency(),l.getInventoryBaseValue(),l.getInventoryPostedAt())).toList();
  return new ReceiptView(receipt.getId(),receipt.getPurchaseOrder().getId(),receipt.getReceivedAt(),receipt.getReference(),receipt.getNotes(),receipt.getCreatedAt(),receipt.getCreatedBy(),lines);
 }
 public record PurchaseOrderLineView(UUID id,int lineNumber,String description,BigDecimal quantity,String unit,BigDecimal unitPrice,BigDecimal lineTotal,BigDecimal receivedQuantity,BigDecimal outstandingQuantity,UUID inventoryPurchasePackId,String inventoryPackLabel,UUID inventoryIngredientId,String inventoryIngredientName,String inventoryBaseUnit,UUID inventoryLocationId,String inventoryLocationName){}
 public record PurchaseOrderView(UUID id,UUID supplierId,String supplierName,LocalDate orderDate,LocalDate expectedDeliveryDate,String currency,String status,String receivingStatus,String notes,Instant createdAt,Instant updatedAt,String createdBy,Instant submittedAt,Instant cancelledAt,String cancellationReason,BigDecimal totalAmount,List<PurchaseOrderLineView> lines){}
 public record ReceiptLineView(UUID id,UUID purchaseOrderLineId,String description,String unit,BigDecimal receivedQuantity,BigDecimal actualUnitPrice,String inventoryPostingStatus,String inventoryPostingNote,BigDecimal inventoryPostedQuantityBase,String inventoryBaseCurrency,BigDecimal inventoryBaseValue,Instant inventoryPostedAt){}
 public record ReceiptView(UUID id,UUID purchaseOrderId,Instant receivedAt,String reference,String notes,Instant createdAt,String createdBy,List<ReceiptLineView> lines){}
}
