package com.aicafe.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff/finance")
public class DailySalesCloseoutController {
    private final DailySalesCloseoutService service;

    public DailySalesCloseoutController(DailySalesCloseoutService service) {
        this.service = service;
    }

    @GetMapping("/daily-summary")
    public DailySalesCloseoutService.DailySummary summary(
            @RequestParam LocalDate businessDate, @RequestParam String timeZone) {
        return service.summary(businessDate, timeZone);
    }

    @GetMapping("/closeouts")
    public List<DailySalesCloseoutService.DailySummary> recent() {
        return service.recent().stream().map(c -> service.summary(c.getBusinessDate(), c.getTimeZone())).toList();
    }

    @PostMapping("/closeouts/open")
    @ResponseStatus(HttpStatus.CREATED)
    public DailySalesCloseoutService.DailySummary open(@Valid @RequestBody OpenCloseoutRequest request,
                                                        Authentication authentication) {
        try {
            DailySalesCloseout closeout = service.open(request.businessDate(), request.timeZone(),
                request.openingCash(), authentication.getName());
            return service.summary(closeout.getBusinessDate(), closeout.getTimeZone());
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "A closeout already exists for this business date and time zone", exception);
        }
    }

    @PostMapping("/closeouts/{id}/close")
    @Transactional
    public DailySalesCloseoutService.DailySummary close(@PathVariable UUID id,
            @Valid @RequestBody CloseCloseoutRequest request, Authentication authentication) {
        try {
            DailySalesCloseout closeout = service.close(id, request.countedCash(),
                request.externalCardBatchTotal(), request.varianceReason(), request.notes(), authentication.getName());
            return DailySalesCloseoutService.DailySummary.from(closeout);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "This closeout was changed by another request; refresh and try again", exception);
        }
    }

    public record OpenCloseoutRequest(@NotNull LocalDate businessDate,
        @NotBlank @Size(max = 64) String timeZone,
        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal openingCash) {}

    public record CloseCloseoutRequest(@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2)
        BigDecimal countedCash,
        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal externalCardBatchTotal,
        @Size(max = 500) String varianceReason, @Size(max = 1000) String notes) {}
}
