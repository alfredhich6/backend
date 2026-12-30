package com.aicafe.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/inventory/recipes")
public class InventoryRecipeController {
    private final InventoryRecipeService service;
    public InventoryRecipeController(InventoryRecipeService service) { this.service = service; }

    @GetMapping
    public List<InventoryRecipeService.RecipeView> list() { return service.list(); }

    @GetMapping("/menu-items/{menuItemId}")
    public List<InventoryRecipeService.RecipeView> history(@PathVariable UUID menuItemId) {
        return service.history(menuItemId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryRecipeService.RecipeView create(@Valid @RequestBody RecipeRequest request,
            Authentication authentication) {
        return service.create(request.menuItemId(), request.yieldQuantity(), request.notes(),
            request.lines().stream().map(line -> new InventoryRecipeService.RecipeLineRequest(
                line.ingredientId(), line.quantityBase(), line.stockLocationId())).toList(), authentication.getName());
    }

    public record RecipeRequest(@NotNull UUID menuItemId,
            @NotNull @DecimalMin("0.000000001") @Digits(integer = 9, fraction = 9) BigDecimal yieldQuantity,
            @Size(max = 1000) String notes,
            @NotEmpty @Size(max = 100) List<@Valid RecipeLine> lines) {}
    public record RecipeLine(@NotNull UUID ingredientId,
            @NotNull @DecimalMin("0.000000001") @Digits(integer = 9, fraction = 9) BigDecimal quantityBase,
            UUID stockLocationId) {}
}
