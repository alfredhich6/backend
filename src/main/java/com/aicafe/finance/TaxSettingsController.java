package com.aicafe.finance;

import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/staff/finance/tax-settings")
public class TaxSettingsController {
    private final TaxSettingsService service;
    private final StaffUserRepository staffUsers;

    public TaxSettingsController(TaxSettingsService service, StaffUserRepository staffUsers) {
        this.service = service;
        this.staffUsers = staffUsers;
    }

    @GetMapping
    public TaxSettingsService.TaxSettings current(Authentication authentication) {
        requireManager(authentication);
        return service.current();
    }

    @PutMapping
    public TaxSettingsService.TaxSettings update(@Valid @RequestBody UpdateTaxSettingsRequest request,
                                                  Authentication authentication) {
        requireManager(authentication);
        if (request.configured() && request.name().trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a tax name when tax is configured");
        }
        return service.update(request.configured(), request.name(), request.rate(),
            request.pricingMode(), authentication.getName());
    }

    private void requireManager(Authentication authentication) {
        boolean manager = authentication != null && staffUsers.findByUsernameIgnoreCase(authentication.getName())
            .filter(user -> user.isActive() && user.getRole() == StaffRole.MANAGER).isPresent();
        if (!manager) throw new ResponseStatusException(HttpStatus.FORBIDDEN,
            "Only an active Manager can manage tax settings");
    }

    public record UpdateTaxSettingsRequest(
        @NotNull Boolean configured,
        @NotBlank @Size(max = 80) String name,
        @NotNull @DecimalMin("0.0000") @DecimalMax("100.0000") @Digits(integer = 3, fraction = 4) BigDecimal rate,
        @NotBlank @Pattern(regexp = "INCLUSIVE|EXCLUSIVE") String pricingMode
    ) {}
}
