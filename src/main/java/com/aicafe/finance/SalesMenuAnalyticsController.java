package com.aicafe.finance;

import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff/finance")
public class SalesMenuAnalyticsController {
    private final SalesMenuAnalyticsService service;

    public SalesMenuAnalyticsController(SalesMenuAnalyticsService service) {
        this.service = service;
    }

    @GetMapping("/sales-analysis")
    public SalesMenuAnalyticsService.SalesAnalysis analyze(
            @RequestParam LocalDate fromDate,
            @RequestParam LocalDate toDate,
            @RequestParam String timeZone) {
        return service.analyze(fromDate, toDate, timeZone);
    }
}
