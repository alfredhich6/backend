package com.aicafe.menu;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
@Entity @Table(name="menu_items")
public class MenuItem {
 @Id @GeneratedValue private UUID id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="category_id",nullable=false) private MenuCategory category;
 @Column(nullable=false,length=120) private String name;
 @Column(length=1000) private String description;
 @Column(nullable=false,precision=10,scale=2) private BigDecimal price;
 @Column(nullable=false) private boolean available=true;
 protected MenuItem() {}
 public UUID getId(){return id;} public MenuCategory getCategory(){return category;}
 public String getName(){return name;} public String getDescription(){return description;}
 public BigDecimal getPrice(){return price;} public boolean isAvailable(){return available;}
}