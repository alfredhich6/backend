package com.aicafe.inventory;

import com.aicafe.menu.MenuItem;
import com.aicafe.menu.MenuItemRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryRecipeService {
    private final InventoryRecipeRepository recipes;
    private final IngredientRepository ingredients;
    private final MenuItemRepository menuItems;
    private final InventoryLocationRepository locations;

    public InventoryRecipeService(InventoryRecipeRepository recipes, IngredientRepository ingredients,
            MenuItemRepository menuItems, InventoryLocationRepository locations) {
        this.recipes = recipes;
        this.ingredients = ingredients;
        this.menuItems = menuItems;
        this.locations = locations;
    }

    @Transactional(readOnly = true)
    public List<RecipeView> list() {
        return recipes.findAllByOrderByCreatedAtDesc().stream().map(RecipeView::from).toList();
    }

    @Transactional(readOnly = true)
    public List<RecipeView> history(UUID menuItemId) {
        if (!menuItems.existsById(menuItemId))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Menu item not found");
        return recipes.findByMenuItem_IdOrderByVersionDesc(menuItemId).stream().map(RecipeView::from).toList();
    }

    @Transactional
    public RecipeView create(UUID menuItemId, BigDecimal yieldQuantity, String notes,
            List<RecipeLineRequest> requestedLines, String actor) {
        validateQuantity(yieldQuantity, "Recipe yield");
        if (requestedLines == null || requestedLines.isEmpty() || requestedLines.size() > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A recipe must contain between 1 and 100 ingredient lines");

        menuItems.lockForRecipeVersion(menuItemId);
        MenuItem menuItem = menuItems.findById(menuItemId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Menu item not found"));

        Set<UUID> uniqueIngredientIds = new HashSet<>();
        int version = recipes.findTopByMenuItem_IdOrderByVersionDesc(menuItemId)
            .map(recipe -> recipe.getVersion() + 1).orElse(1);
        InventoryRecipe recipe = new InventoryRecipe(menuItem, version,
            yieldQuantity.setScale(9, RoundingMode.UNNECESSARY), notes, actor);

        int order = 0;
        for (RecipeLineRequest line : requestedLines) {
            if (line.ingredientId() == null || !uniqueIngredientIds.add(line.ingredientId()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each ingredient may appear only once in a recipe version");
            validateQuantity(line.quantityBase(), "Ingredient quantity");
            Ingredient ingredient = ingredients.findById(line.ingredientId())
                .filter(Ingredient::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "One or more ingredients are missing or inactive"));
            InventoryLocation stockLocation = line.stockLocationId() == null ? null : locations.findById(line.stockLocationId())
                .filter(InventoryLocation::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Each assigned recipe stock location must exist and be active"));
            recipe.addLine(new InventoryRecipeLine(ingredient, stockLocation,
                line.quantityBase().setScale(9, RoundingMode.UNNECESSARY), order++));
        }
        return RecipeView.from(recipes.saveAndFlush(recipe));
    }

    private void validateQuantity(BigDecimal value, String label) {
        if (value == null || value.signum() <= 0 || value.scale() > 9 || value.precision() > 18)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                label + " must be positive with at most 9 decimal places");
    }

    public record RecipeLineRequest(UUID ingredientId, BigDecimal quantityBase, UUID stockLocationId) {}
    public record RecipeLineView(UUID id, UUID ingredientId, String ingredientName, String baseUnit,
            BigDecimal quantityBase, int lineOrder, UUID stockLocationId, String stockLocationName) {
        static RecipeLineView from(InventoryRecipeLine line) {
            Ingredient ingredient = line.getIngredient();
            InventoryLocation location = line.getStockLocation();
            return new RecipeLineView(line.getId(), ingredient.getId(), ingredient.getName(),
                ingredient.getBaseUnit(), line.getQuantityBase(), line.getLineOrder(),
                location == null ? null : location.getId(), location == null ? null : location.getName());
        }
    }
    public record RecipeView(UUID id, UUID menuItemId, String menuItemName, int version,
            BigDecimal yieldQuantity, String yieldUnit, String notes, String createdBy,
            java.time.Instant createdAt, List<RecipeLineView> lines) {
        static RecipeView from(InventoryRecipe recipe) {
            return new RecipeView(recipe.getId(), recipe.getMenuItem().getId(), recipe.getMenuItem().getName(),
                recipe.getVersion(), recipe.getYieldQuantity(), recipe.getYieldUnit(), recipe.getNotes(),
                recipe.getCreatedBy(), recipe.getCreatedAt(),
                recipe.getLines().stream().map(RecipeLineView::from).toList());
        }
    }
}
