package com.aicafe.purchasing;
import com.aicafe.finance.Supplier;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
@Entity @Table(name="purchase_orders")
public class PurchaseOrder {
 @Id @GeneratedValue private UUID id;
 @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="supplier_id",nullable=false) private Supplier supplier;
 @Column(name="order_date",nullable=false) private LocalDate orderDate;
 @Column(name="expected_delivery_date") private LocalDate expectedDeliveryDate;
 @Column(nullable=false,length=3) private String currency;
 @Column(nullable=false,length=20) private String status;
 @Column(length=1000) private String notes;
 @Column(name="created_at",nullable=false) private Instant createdAt;
 @Column(name="updated_at",nullable=false) private Instant updatedAt;
 @Column(name="created_by",nullable=false,length=32) private String createdBy;
 @Column(name="submitted_at") private Instant submittedAt;
 @Column(name="cancelled_at") private Instant cancelledAt;
 @Column(name="cancellation_reason",length=500) private String cancellationReason;
 @Version private Long version;
 @OneToMany(mappedBy="purchaseOrder",cascade=CascadeType.ALL,orphanRemoval=true,fetch=FetchType.LAZY)
 @OrderBy("lineNumber ASC") private List<PurchaseOrderLine> lines=new ArrayList<>();
 protected PurchaseOrder() {}
 public PurchaseOrder(Supplier supplier,LocalDate orderDate,LocalDate expectedDeliveryDate,String currency,String notes,String createdBy){
  this.supplier=supplier;this.orderDate=orderDate;this.expectedDeliveryDate=expectedDeliveryDate;this.currency=currency;
  this.notes=clean(notes);this.createdBy=createdBy;this.status="DRAFT";this.createdAt=Instant.now();this.updatedAt=createdAt;
 }
 public void replaceLines(List<PurchaseOrderLine> replacement){
  if(!"DRAFT".equals(status)) throw new IllegalStateException("Only draft purchase orders can be edited");
  lines.clear();int n=1;for(PurchaseOrderLine line:replacement){line.attach(this,n++);lines.add(line);}updatedAt=Instant.now();
 }
 public void updateHeader(Supplier supplier,LocalDate orderDate,LocalDate expected,String currency,String notes){
  if(!"DRAFT".equals(status)) throw new IllegalStateException("Only draft purchase orders can be edited");
  this.supplier=supplier;this.orderDate=orderDate;this.expectedDeliveryDate=expected;this.currency=currency;this.notes=clean(notes);this.updatedAt=Instant.now();
 }
 public void submit(){if(!"DRAFT".equals(status))throw new IllegalStateException("Only draft purchase orders can be submitted");if(lines.isEmpty())throw new IllegalStateException("A purchase order must contain at least one line");status="ORDERED";submittedAt=Instant.now();updatedAt=submittedAt;}
 public void cancel(String reason){if(!"DRAFT".equals(status)&&!"ORDERED".equals(status))throw new IllegalStateException("Only draft or ordered purchase orders can be cancelled");cancellationReason=clean(reason);if(cancellationReason==null)throw new IllegalArgumentException("A cancellation reason is required");status="CANCELLED";cancelledAt=Instant.now();updatedAt=cancelledAt;}
 private String clean(String v){return v==null||v.isBlank()?null:v.trim();}
 public UUID getId(){return id;} public Supplier getSupplier(){return supplier;} public LocalDate getOrderDate(){return orderDate;}
 public LocalDate getExpectedDeliveryDate(){return expectedDeliveryDate;} public String getCurrency(){return currency;} public String getStatus(){return status;}
 public String getNotes(){return notes;} public Instant getCreatedAt(){return createdAt;} public Instant getUpdatedAt(){return updatedAt;}
 public String getCreatedBy(){return createdBy;} public Instant getSubmittedAt(){return submittedAt;} public Instant getCancelledAt(){return cancelledAt;}
 public String getCancellationReason(){return cancellationReason;} public List<PurchaseOrderLine> getLines(){return List.copyOf(lines);}
}
