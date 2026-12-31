package com.aicafe.finance;

import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff/finance")
public class ProfitabilityReportingController {
    private final ProfitabilityReportingService service;

    public ProfitabilityReportingController(ProfitabilityReportingService service) {
        this.service = service;
    }

    @GetMapping("/profitability")
    public ProfitabilityReportingService.ProfitabilityReport report(
            @RequestParam LocalDate fromDate,
            @RequestParam LocalDate toDate,
            @RequestParam String timeZone) {
        return service.report(fromDate, toDate, timeZone);
    }
}
