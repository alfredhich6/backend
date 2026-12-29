package com.aicafe.finance;

import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff/finance")
public class FinanceOverviewController {
    private final FinanceOverviewService service;

    public FinanceOverviewController(FinanceOverviewService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    public FinanceOverviewService.FinanceOverview overview(
            @RequestParam LocalDate fromDate,
            @RequestParam LocalDate toDate,
            @RequestParam String timeZone) {
        return service.overview(fromDate, toDate, timeZone);
    }
}
