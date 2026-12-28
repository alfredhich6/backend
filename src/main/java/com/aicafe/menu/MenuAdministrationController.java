package com.aicafe.menu;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/menu")
public class MenuAdministrationController {
    private final MenuAdministrationService service;

    public MenuAdministrationController(MenuAdministrationService service) {
        this.service = service;
    }

    @GetMapping("/categories")
    public List<CategoryResponse> categories() {
        return service.listCategories().stream().map(CategoryResponse::from).toList();
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryResponse createCategory(@Valid @RequestBody CategoryRequest request) {
        return CategoryResponse.from(service.createCategory(request.name().trim(), request.sortOrder(), request.active()));
    }

    @PutMapping("/categories/{id}")
    public CategoryResponse updateCategory(@PathVariable UUID id, @Valid @RequestBody CategoryRequest request) {
        return CategoryResponse.from(service.updateCategory(id, request.name().trim(), request.sortOrder(), request.active()));
    }

    @GetMapping("/items")
    public List<ItemResponse> items() {
        return service.listItems().stream().map(ItemResponse::from).toList();
    }

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    public ItemResponse createItem(@Valid @RequestBody ItemRequest request) {
        return ItemResponse.from(service.createItem(request.categoryId(), request.name().trim(),
            request.description(), request.price(), request.available()));
    }

    @PutMapping("/items/{id}")
    public ItemResponse updateItem(@PathVariable UUID id, @Valid @RequestBody ItemRequest request) {
        return ItemResponse.from(service.updateItem(id, request.categoryId(), request.name().trim(),
            request.description(), request.price(), request.available()));
    }

    @PatchMapping("/items/{id}/availability")
    public ItemResponse setAvailability(@PathVariable UUID id, @Valid @RequestBody AvailabilityRequest request) {
        return ItemResponse.from(service.setItemAvailable(id, request.available()));
    }

    public record CategoryRequest(@NotBlank @Size(max = 80) String name,
                                  @Min(0) @Max(100000) int sortOrder,
                                  @NotNull Boolean active) {}
    public record ItemRequest(@NotNull UUID categoryId,
                              @NotBlank @Size(max = 120) String name,
                              @Size(max = 1000) String description,
                              @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal price,
                              @NotNull Boolean available) {}
    public record AvailabilityRequest(@NotNull Boolean available) {}
    public record CategoryResponse(UUID id, String name, int sortOrder, boolean active) {
        static CategoryResponse from(MenuCategory category) {
            return new CategoryResponse(category.getId(), category.getName(), category.getSortOrder(), category.isActive());
        }
    }
    public record ItemResponse(UUID id, UUID categoryId, String categoryName, String name,
                               String description, BigDecimal price, boolean available) {
        static ItemResponse from(MenuItem item) {
            return new ItemResponse(item.getId(), item.getCategory().getId(), item.getCategory().getName(),
                item.getName(), item.getDescription(), item.getPrice(), item.isAvailable());
        }
    }
}