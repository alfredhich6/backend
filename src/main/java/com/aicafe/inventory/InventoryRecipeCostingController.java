package com.aicafe.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff/inventory/valuation/recipe-costs")
@PreAuthorize("hasRole('MANAGER')")
public class InventoryRecipeCostingController {
    private final InventoryRecipeCostingService service;
    public InventoryRecipeCostingController(InventoryRecipeCostingService service) { this.service = service; }

    @GetMapping
    public List<InventoryRecipeCostingService.RecipeCostView> estimates(@RequestParam UUID locationId) {
        return service.estimates(locationId);
    }
}
