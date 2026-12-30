package com.aicafe.inventory;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryMasterDataService {
    private static final Set<String> BASE_UNITS = Set.of("G", "KG", "ML", "L", "EACH");
    private final IngredientRepository ingredients;
    private final InventoryLocationRepository locations;

    public InventoryMasterDataService(IngredientRepository ingredients, InventoryLocationRepository locations) {
        this.ingredients = ingredients;
        this.locations = locations;
    }

    @Transactional(readOnly = true)
    public List<IngredientView> ingredients() {
        return ingredients.findAllByOrderByNameAsc().stream().map(IngredientView::from).toList();
    }

    @Transactional
    public IngredientView createIngredient(String name, String baseUnit, String notes) {
        String normalizedUnit = baseUnit.trim().toUpperCase(Locale.ROOT);
        if (!BASE_UNITS.contains(normalizedUnit))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Base unit must be G, KG, ML, L, or EACH");
        if (ingredients.existsByNameIgnoreCase(name.trim()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An ingredient with this name already exists");
        try {
            return IngredientView.from(ingredients.saveAndFlush(new Ingredient(name, normalizedUnit, notes)));
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An ingredient with this name already exists", ex);
        }
    }

    @Transactional
    public IngredientView setIngredientActive(UUID id, boolean active) {
        Ingredient ingredient = ingredients.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ingredient not found"));
        ingredient.setActive(active);
        return IngredientView.from(ingredients.saveAndFlush(ingredient));
    }

    @Transactional(readOnly = true)
    public List<LocationView> locations() {
        return locations.findAllByOrderByNameAsc().stream().map(LocationView::from).toList();
    }

    @Transactional
    public LocationView createLocation(String name, String description) {
        if (locations.existsByNameIgnoreCase(name.trim()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An inventory location with this name already exists");
        try {
            return LocationView.from(locations.saveAndFlush(new InventoryLocation(name, description)));
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An inventory location with this name already exists", ex);
        }
    }

    @Transactional
    public LocationView setLocationActive(UUID id, boolean active) {
        InventoryLocation location = locations.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory location not found"));
        location.setActive(active);
        return LocationView.from(locations.saveAndFlush(location));
    }

    public record IngredientView(UUID id, String name, String baseUnit, String notes, boolean active,
                                 java.time.Instant createdAt) {
        static IngredientView from(Ingredient i) {
            return new IngredientView(i.getId(), i.getName(), i.getBaseUnit(), i.getNotes(), i.isActive(), i.getCreatedAt());
        }
    }
    public record LocationView(UUID id, String name, String description, boolean active, java.time.Instant createdAt) {
        static LocationView from(InventoryLocation l) {
            return new LocationView(l.getId(), l.getName(), l.getDescription(), l.isActive(), l.getCreatedAt());
        }
    }
}
