package com.aicafe.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/inventory")
public class InventoryMasterDataController {
    private final InventoryMasterDataService service;
    public InventoryMasterDataController(InventoryMasterDataService service) { this.service = service; }

    @GetMapping("/ingredients")
    public List<InventoryMasterDataService.IngredientView> ingredients() { return service.ingredients(); }

    @PostMapping("/ingredients")
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryMasterDataService.IngredientView createIngredient(@Valid @RequestBody IngredientRequest request) {
        return service.createIngredient(request.name(), request.baseUnit(), request.notes());
    }

    @PatchMapping("/ingredients/{id}/active")
    public InventoryMasterDataService.IngredientView setIngredientActive(@PathVariable UUID id,
        @Valid @RequestBody ActiveRequest request) {
        return service.setIngredientActive(id, request.active());
    }

    @GetMapping("/locations")
    public List<InventoryMasterDataService.LocationView> locations() { return service.locations(); }

    @PostMapping("/locations")
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryMasterDataService.LocationView createLocation(@Valid @RequestBody LocationRequest request) {
        return service.createLocation(request.name(), request.description());
    }

    @PatchMapping("/locations/{id}/active")
    public InventoryMasterDataService.LocationView setLocationActive(@PathVariable UUID id,
        @Valid @RequestBody ActiveRequest request) {
        return service.setLocationActive(id, request.active());
    }

    public record IngredientRequest(@NotBlank @Size(max=120) String name,
        @NotBlank @Pattern(regexp="(?i)G|KG|ML|L|EACH") String baseUnit, @Size(max=500) String notes) {}
    public record LocationRequest(@NotBlank @Size(max=120) String name, @Size(max=500) String description) {}
    public record ActiveRequest(@NotNull Boolean active) {}
}
