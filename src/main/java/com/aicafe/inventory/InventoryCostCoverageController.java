package com.aicafe.inventory;

import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/inventory/cost-coverage")
public class InventoryCostCoverageController {
    private final InventoryCostCoverageService service;
    public InventoryCostCoverageController(InventoryCostCoverageService service) { this.service = service; }

    @GetMapping
    public InventoryCostCoverageService.CostCoverageReport report(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam String timeZone) {
        return service.report(fromDate, toDate, timeZone);
    }
}
