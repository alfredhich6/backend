package com.aicafe.purchasing;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/staff/purchasing")
public class SupplierHistoryController {
    private final SupplierHistoryService service;

    public SupplierHistoryController(SupplierHistoryService service) {
        this.service = service;
    }

    @GetMapping("/history")
    public List<SupplierHistoryService.PurchaseHistoryView> history(
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) String search) {
        return service.history(supplierId, from, to, search);
    }

    @GetMapping("/suppliers/{supplierId}/performance")
    public SupplierHistoryService.SupplierPerformanceView performance(
            @PathVariable UUID supplierId,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to) {
        return service.performance(supplierId, from, to);
    }
}
