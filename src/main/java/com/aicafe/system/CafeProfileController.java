package com.aicafe.system;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

@RestController
public class CafeProfileController {
    private final CafeProfileService service;
    public CafeProfileController(CafeProfileService service) { this.service = service; }

    @GetMapping("/api/v1/system/profile")
    public CafeProfileService.CafeProfile publicProfile() { return service.profile(); }

    @GetMapping("/api/v1/staff/settings")
    public CafeProfileService.CafeProfile staffProfile() { return service.profile(); }

    @PutMapping("/api/v1/staff/settings")
    public CafeProfileService.CafeProfile update(@Valid @RequestBody ProfileRequest request) {
        return service.update(request.displayName(), request.tagline(), request.contactEmail(),
            request.contactPhone(), request.address(), request.allowCustomerOrders());
    }

    public record ProfileRequest(
        @NotBlank @Size(max = 100) String displayName,
        @NotBlank @Size(max = 180) String tagline,
        @Email @Size(max = 254) String contactEmail,
        @Size(max = 40) String contactPhone,
        @Size(max = 300) String address,
        boolean allowCustomerOrders
    ) {}
}
