package com.aicafe.purchasing;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;
@Entity @Table(name="purchase_order_lines")
public class PurchaseOrderLine {
 @Id @GeneratedValue private UUID id;
 @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="purchase_order_id",nullable=false) private PurchaseOrder purchaseOrder;
 @Column(name="line_number",nullable=false) private int lineNumber;
 @Column(nullable=false,length=200) private String description;
 @Column(nullable=false,precision=18,scale=6) private BigDecimal quantity;
 @Column(nullable=false,length=30) private String unit;
 @Column(name="unit_price",nullable=false,precision=14,scale=2) private BigDecimal unitPrice;
 @Column(name="line_total",nullable=false,precision=18,scale=2) private BigDecimal lineTotal;
 protected PurchaseOrderLine(){}
 public PurchaseOrderLine(String description,BigDecimal quantity,String unit,BigDecimal unitPrice){
  this.description=description.trim();this.quantity=quantity;this.unit=unit.trim();this.unitPrice=unitPrice;
  this.lineTotal=quantity.multiply(unitPrice).setScale(2,RoundingMode.HALF_UP);
 }
 void attach(PurchaseOrder order,int number){purchaseOrder=order;lineNumber=number;}
 public UUID getId(){return id;} public int getLineNumber(){return lineNumber;} public String getDescription(){return description;}
 public BigDecimal getQuantity(){return quantity;} public String getUnit(){return unit;} public BigDecimal getUnitPrice(){return unitPrice;} public BigDecimal getLineTotal(){return lineTotal;}
}
