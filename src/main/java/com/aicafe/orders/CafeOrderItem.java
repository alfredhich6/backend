package com.aicafe.orders;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
@Entity @Table(name="cafe_order_items")
public class CafeOrderItem {
 @Id @GeneratedValue private UUID id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="order_id",nullable=false) private CafeOrder order;
 @Column(name="menu_item_id",nullable=false) private UUID menuItemId;
 @Column(name="item_name",nullable=false,length=120) private String itemName;
 @Column(nullable=false) private int quantity;
 @Column(name="unit_price",nullable=false,precision=10,scale=2) private BigDecimal unitPrice;
 protected CafeOrderItem(){}
 public CafeOrderItem(UUID menuItemId,String name,int quantity,BigDecimal price){
  this.menuItemId=menuItemId;this.itemName=name;this.quantity=quantity;this.unitPrice=price;
 }
 void setOrder(CafeOrder order){this.order=order;}
 public UUID getMenuItemId(){return menuItemId;} public String getItemName(){return itemName;}
 public int getQuantity(){return quantity;} public BigDecimal getUnitPrice(){return unitPrice;}
}