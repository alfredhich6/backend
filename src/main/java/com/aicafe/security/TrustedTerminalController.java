package com.aicafe.security;

import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/staff/terminals")
public class TrustedTerminalController {
    private final TrustedTerminalService service;
    private final StaffUserRepository users;
    private final boolean forceSecureCookie;

    public TrustedTerminalController(TrustedTerminalService service, StaffUserRepository users,
            @Value("${app.staff-terminal.cookie-secure:false}") boolean forceSecureCookie) {
        this.service = service;
        this.users = users;
        this.forceSecureCookie = forceSecureCookie;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EnrollmentResponse enroll(@Valid @RequestBody EnrollRequest request, Authentication authentication,
            HttpServletRequest servletRequest, HttpServletResponse response) {
        StaffUser manager = users.findByUsernameIgnoreCase(authentication.getName())
            .filter(u -> u.isActive() && u.getRole() == StaffRole.MANAGER)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Active Manager account required"));
        var enrollment = service.enroll(request.label(), request.assignedStaffUserId(), manager.getUsername());
        boolean secure = forceSecureCookie || servletRequest.isSecure();
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(TrustedTerminalAuthenticationFilter.COOKIE_NAME, enrollment.rawToken())
            .httpOnly(true).secure(secure).sameSite("Lax").path("/api/v1/staff")
            .maxAge(Duration.between(Instant.now(), enrollment.terminal().getExpiresAt())).build().toString());
        HttpSession session = servletRequest.getSession(false);
        if (session != null) session.invalidate();
        return new EnrollmentResponse(enrollment.terminal().getId(), enrollment.terminal().getLabel(),
            enrollment.assignedUser().getUsername(), enrollment.assignedUser().getRole(),
            enrollment.terminal().getExpiresAt());
    }

    @GetMapping
    public List<TerminalResponse> list() {
        return service.list().stream().map(v -> new TerminalResponse(v.terminal().getId(),
            v.terminal().getLabel(), v.assignedUser() == null ? "(account unavailable)" : v.assignedUser().getUsername(),
            v.assignedUser() == null ? null : v.assignedUser().getRole(), v.terminal().getCreatedAt(),
            v.terminal().getLastUsedAt(), v.terminal().getExpiresAt(), v.terminal().getRevokedAt())).toList();
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable UUID id) { service.revoke(id); }

    @GetMapping("/current")
    public CurrentTerminalResponse current(Authentication authentication, HttpServletRequest request) {
        String token = cookieValue(request);
        StaffUser account = users.findByUsernameIgnoreCase(authentication.getName())
            .filter(StaffUser::isActive)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Active staff account required"));
        boolean authorized = service.findCurrent(token).isPresent();
        return new CurrentTerminalResponse(account.getUsername(), account.getRole(), authorized);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        String token = cookieValue(request);
        service.revokeCurrent(token);
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(TrustedTerminalAuthenticationFilter.COOKIE_NAME, "")
            .httpOnly(true).secure(forceSecureCookie || request.isSecure()).sameSite("Lax")
            .path("/api/v1/staff").maxAge(Duration.ZERO).build().toString());
    }

    private String cookieValue(HttpServletRequest request) {
        var cookies = request.getCookies();
        if (cookies == null) return null;
        for (var cookie : cookies)
            if (TrustedTerminalAuthenticationFilter.COOKIE_NAME.equals(cookie.getName())) return cookie.getValue();
        return null;
    }

    public record EnrollRequest(@NotBlank @Size(max = 80) String label, @NotNull UUID assignedStaffUserId) {}
    public record EnrollmentResponse(UUID id, String label, String assignedUsername, StaffRole assignedRole, Instant expiresAt) {}
    public record TerminalResponse(UUID id, String label, String assignedUsername, StaffRole assignedRole,
            Instant createdAt, Instant lastUsedAt, Instant expiresAt, Instant revokedAt) {}
    public record CurrentTerminalResponse(String username, StaffRole role, boolean authorized) {}
}