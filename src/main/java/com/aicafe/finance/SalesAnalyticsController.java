package com.aicafe.finance;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff/finance")
public class SalesAnalyticsController {
    private final SalesAnalyticsService service;

    public SalesAnalyticsController(SalesAnalyticsService service) {
        this.service = service;
    }

    @GetMapping("/analytics")
    public SalesAnalyticsService.AnalyticsResponse report(
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam String timeZone,
            @RequestParam(required = false) String orderType,
            @RequestParam(required = false) String paymentStatus,
            @RequestParam(required = false) String tenderMethod,
            @RequestParam(defaultValue = "false") boolean comparePrevious,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return service.report(from, to, timeZone, orderType, paymentStatus, tenderMethod,
            comparePrevious, page, size);
    }

    @GetMapping(value = "/analytics/export.csv", produces = "text/csv")
    public ResponseEntity<String> export(
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam String timeZone,
            @RequestParam(required = false) String orderType,
            @RequestParam(required = false) String paymentStatus,
            @RequestParam(required = false) String tenderMethod) {
        String csv = service.exportCsv(from, to, timeZone, orderType, paymentStatus, tenderMethod);
        return ResponseEntity.ok()
            .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"sales-report-" + from + "-to-" + to + ".csv\"")
            .body(csv);
    }
}
