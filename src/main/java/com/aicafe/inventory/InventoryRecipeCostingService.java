package com.aicafe.inventory;

import com.aicafe.menu.MenuItem;
import com.aicafe.menu.MenuItemRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryRecipeCostingService {
    private static final int VALUE_SCALE = 9;
    private static final int PERCENT_SCALE = 2;

    private final InventoryRecipeRepository recipes;
    private final MenuItemRepository menuItems;
    private final InventoryLocationRepository locations;
    private final InventoryValuationBalanceRepository valuationBalances;
    private final InventoryStockMovementRepository movements;
    private final InventoryCostingSettingsRepository settings;

    public InventoryRecipeCostingService(InventoryRecipeRepository recipes, MenuItemRepository menuItems,
            InventoryLocationRepository locations, InventoryValuationBalanceRepository valuationBalances,
            InventoryStockMovementRepository movements, InventoryCostingSettingsRepository settings) {
        this.recipes = recipes;
        this.menuItems = menuItems;
        this.locations = locations;
        this.valuationBalances = valuationBalances;
        this.movements = movements;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public List<RecipeCostView> estimates(UUID locationId) {
        InventoryLocation location = locations.findById(locationId)
            .filter(InventoryLocation::isActive)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Active inventory location not found"));
        String baseCurrency = settings.findById(1)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Inventory costing settings are unavailable"))
            .getBaseCurrency();

        Map<UUID, InventoryRecipe> latestRecipes = new HashMap<>();
        for (InventoryRecipe recipe : recipes.findAllByOrderByCreatedAtDesc()) {
            UUID menuItemId = recipe.getMenuItem().getId();
            latestRecipes.merge(menuItemId, recipe,
                (left, right) -> left.getVersion() >= right.getVersion() ? left : right);
        }

        Map<String, InventoryValuationBalance> values = valuationBalances.findAll().stream()
            .collect(Collectors.toMap(b -> key(b.getIngredient().getId(), b.getLocation().getId()), b -> b));
        Map<String, BigDecimal> quantities = new HashMap<>();
        for (Object[] row : movements.balances()) {
            quantities.put(key((UUID) row[0], (UUID) row[3]), ((BigDecimal) row[5]));
        }

        return menuItems.findAllByOrderByCategorySortOrderAscNameAsc().stream()
            .map(item -> estimate(item, latestRecipes.get(item.getId()), location, baseCurrency, values, quantities))
            .toList();
    }

    private RecipeCostView estimate(MenuItem item, InventoryRecipe recipe, InventoryLocation location,
            String baseCurrency, Map<String, InventoryValuationBalance> values, Map<String, BigDecimal> quantities) {
        if (recipe == null) {
            return new RecipeCostView(item.getId(), item.getName(), item.isAvailable(), location.getId(),
                location.getName(), null, null, null, null, 0, 0, 0,
                BigDecimal.ZERO.setScale(PERCENT_SCALE), "NO_RECIPE", null, null, baseCurrency, List.of());
        }

        int valuedLines = 0;
        BigDecimal batchCost = BigDecimal.ZERO.setScale(VALUE_SCALE, RoundingMode.HALF_UP);
        java.util.ArrayList<RecipeLineCostView> lineViews = new java.util.ArrayList<>();
        for (InventoryRecipeLine line : recipe.getLines()) {
            Ingredient ingredient = line.getIngredient();
            InventoryLocation costLocation = line.getStockLocation() == null ? location : line.getStockLocation();
            String key = key(ingredient.getId(), costLocation.getId());
            InventoryValuationBalance state = values.get(key);
            BigDecimal onHand = quantities.getOrDefault(key, BigDecimal.ZERO);
            String valuationStatus;
            BigDecimal averageUnitCost = null;
            BigDecimal lineCost = null;
            if (state == null) {
                valuationStatus = "UNVALUED";
            } else if (!state.getCurrency().equals(baseCurrency) || !"VALUED".equals(state.getStatus())
                    || state.getQuantityBase().compareTo(onHand) != 0) {
                valuationStatus = "OUT_OF_SYNC";
            } else {
                averageUnitCost = state.averageUnitCost();
                if (averageUnitCost == null) {
                    valuationStatus = "NO_AVERAGE";
                } else {
                    valuationStatus = "VALUED";
                    lineCost = line.getQuantityBase().multiply(averageUnitCost)
                        .setScale(VALUE_SCALE, RoundingMode.HALF_UP);
                    batchCost = batchCost.add(lineCost).setScale(VALUE_SCALE, RoundingMode.HALF_UP);
                    valuedLines++;
                }
            }
            lineViews.add(new RecipeLineCostView(ingredient.getId(), ingredient.getName(), ingredient.getBaseUnit(),
                line.getQuantityBase(), onHand, valuationStatus, averageUnitCost, lineCost,
                costLocation.getId(), costLocation.getName()));
        }

        int lineCount = lineViews.size();
        int missingLines = lineCount - valuedLines;
        BigDecimal coverage = BigDecimal.valueOf(valuedLines).multiply(BigDecimal.valueOf(100))
            .divide(BigDecimal.valueOf(lineCount), PERCENT_SCALE, RoundingMode.HALF_UP);
        boolean complete = missingLines == 0;
        BigDecimal costPerUnit = complete
            ? batchCost.divide(recipe.getYieldQuantity(), VALUE_SCALE, RoundingMode.HALF_UP) : null;

        return new RecipeCostView(item.getId(), item.getName(), item.isAvailable(), location.getId(),
            location.getName(), recipe.getId(), recipe.getVersion(), recipe.getYieldQuantity(),
            recipe.getYieldUnit(), lineCount, valuedLines, missingLines, coverage,
            complete ? "COSTED_ESTIMATE" : "INCOMPLETE_COST",
            complete ? batchCost : null, costPerUnit, baseCurrency, List.copyOf(lineViews));
    }

    private String key(UUID ingredientId, UUID locationId) {
        return ingredientId + ":" + locationId;
    }

    public record RecipeCostView(UUID menuItemId, String menuItemName, boolean menuItemAvailable,
        UUID locationId, String locationName, UUID recipeId, Integer recipeVersion,
        BigDecimal yieldQuantity, String yieldUnit, int lineCount, int valuedLineCount,
        int missingLineCount, BigDecimal costCoveragePercentage, String status,
        BigDecimal estimatedBatchCost, BigDecimal estimatedCostPerMenuUnit, String currency,
        List<RecipeLineCostView> lines) {}

    public record RecipeLineCostView(UUID ingredientId, String ingredientName, String baseUnit,
        BigDecimal recipeQuantityBase, BigDecimal onHand, String valuationStatus,
        BigDecimal averageUnitCost, BigDecimal estimatedLineCost, UUID stockLocationId, String stockLocationName) {}
}
