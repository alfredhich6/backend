package com.aicafe.setup;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/setup")
public class SetupController {
    private final InitialManagerSetupService setup;
    public SetupController(InitialManagerSetupService setup) { this.setup = setup; }

    @GetMapping("/status")
    public Map<String, Boolean> status() { return Map.of("setupRequired", !setup.isSetupComplete()); }

    @PostMapping("/manager")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> createManager(@Valid @RequestBody CreateManagerRequest body,
                                              HttpServletRequest request) {
        if (!isLoopback(request.getRemoteAddr()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Initial setup is only allowed from localhost");
        setup.createInitialManager(body.username(), body.password());
        return Map.of("status", "created");
    }

    static boolean isLoopback(String address) {
        if (address == null) return false;
        if ("::1".equals(address) || "0:0:0:0:0:0:0:1".equalsIgnoreCase(address)) return true;
        return address.matches("127(?:\\.[0-9]{1,3}){3}");
    }

    public record CreateManagerRequest(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{3,32}") String username,
        @NotBlank @Size(min = 12, max = 72) String password) {}
}
