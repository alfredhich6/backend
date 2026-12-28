package com.aicafe.menu;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MenuAdministrationService {
    private final MenuCategoryRepository categories;
    private final MenuItemRepository items;

    public MenuAdministrationService(MenuCategoryRepository categories, MenuItemRepository items) {
        this.categories = categories;
        this.items = items;
    }

    @Transactional(readOnly = true)
    public List<MenuCategory> listCategories() {
        return categories.findAllByOrderBySortOrderAscNameAsc();
    }

    @Transactional
    public MenuCategory createCategory(String name, int sortOrder, boolean active) {
        if (categories.existsByNameIgnoreCase(name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category name is already in use");
        }
        try {
            return categories.saveAndFlush(new MenuCategory(name, sortOrder, active));
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category name is already in use");
        }
    }

    @Transactional
    public MenuCategory updateCategory(UUID id, String name, int sortOrder, boolean active) {
        MenuCategory category = categories.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
        if (categories.existsByNameIgnoreCase(name) && !category.getName().equalsIgnoreCase(name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category name is already in use");
        }
        category.update(name, sortOrder, active);
        try {
            return categories.saveAndFlush(category);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category name is already in use");
        }
    }

    @Transactional(readOnly = true)
    public List<MenuItem> listItems() {
        return items.findAllByOrderByCategorySortOrderAscNameAsc();
    }

    @Transactional
    public MenuItem createItem(UUID categoryId, String name, String description, BigDecimal price, boolean available) {
        MenuCategory category = activeCategory(categoryId);
        return items.saveAndFlush(new MenuItem(category, name, description, price, available));
    }

    @Transactional
    public MenuItem updateItem(UUID id, UUID categoryId, String name, String description, BigDecimal price, boolean available) {
        MenuItem item = items.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Menu item not found"));
        item.update(activeCategory(categoryId), name, description, price, available);
        return items.saveAndFlush(item);
    }

    @Transactional
    public MenuItem setItemAvailable(UUID id, boolean available) {
        MenuItem item = items.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Menu item not found"));
        if (available && !item.getCategory().isActive()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Activate the category before making this item available");
        }
        item.setAvailable(available);
        return items.saveAndFlush(item);
    }

    private MenuCategory activeCategory(UUID id) {
        MenuCategory category = categories.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
        if (!category.isActive()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Menu items must belong to an active category");
        }
        return category;
    }
}