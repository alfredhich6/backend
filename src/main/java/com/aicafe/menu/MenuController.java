package com.aicafe.menu;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/menu")
public class MenuController {
 private final MenuCategoryRepository categories; private final MenuItemRepository items;
 public MenuController(MenuCategoryRepository categories,MenuItemRepository items){this.categories=categories;this.items=items;}
 @GetMapping("/categories") public List<CategoryResponse> categories(){
  return categories.findAllByActiveTrueOrderBySortOrderAscNameAsc().stream().map(c->new CategoryResponse(c.getId(),c.getName(),c.getSortOrder())).toList();
 }
 @GetMapping("/items") public List<MenuItemResponse> items(){
  return items.findAllByAvailableTrueAndCategoryActiveTrueOrderByCategorySortOrderAscNameAsc().stream()
   .map(i->new MenuItemResponse(i.getId(),i.getCategory().getId(),i.getCategory().getName(),i.getName(),i.getDescription(),i.getPrice())).toList();
 }
 public record CategoryResponse(UUID id,String name,int sortOrder){}
 public record MenuItemResponse(UUID id,UUID categoryId,String categoryName,String name,String description,BigDecimal price){}
}