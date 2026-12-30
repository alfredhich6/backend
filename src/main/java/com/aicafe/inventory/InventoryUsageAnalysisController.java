package com.aicafe.inventory;

import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/inventory/usage-analysis")
public class InventoryUsageAnalysisController {
    private final InventoryUsageAnalysisService service;
    public InventoryUsageAnalysisController(InventoryUsageAnalysisService service) { this.service = service; }

    @GetMapping
    public InventoryUsageAnalysisService.UsageAnalysis analyze(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam String timeZone) {
        return service.analyze(fromDate, toDate, timeZone);
    }
}
