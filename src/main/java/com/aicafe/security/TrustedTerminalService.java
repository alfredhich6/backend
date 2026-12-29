package com.aicafe.security;

import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TrustedTerminalService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final TrustedTerminalRepository terminals;
    private final StaffUserRepository users;
    private final int ttlDays;

    public TrustedTerminalService(TrustedTerminalRepository terminals, StaffUserRepository users,
            @Value("${app.staff-terminal.ttl-days:30}") int ttlDays) {
        this.terminals = terminals;
        this.users = users;
        this.ttlDays = Math.max(1, Math.min(ttlDays, 90));
    }

    @Transactional
    public Enrollment enroll(String label, UUID assignedUserId, String managerUsername) {
        StaffUser manager = users.findByUsernameIgnoreCase(managerUsername)
            .filter(u -> u.isActive() && u.getRole() == StaffRole.MANAGER)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Active Manager account required"));
        StaffUser assigned = users.findById(assignedUserId)
            .filter(u -> u.isActive() && (u.getRole() == StaffRole.STAFF || u.getRole() == StaffRole.MANAGER))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an existing active staff or Manager account"));
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        TrustedTerminal terminal = terminals.saveAndFlush(new TrustedTerminal(
            label.trim(), assigned.getId(), manager.getId(), hash(rawToken),
            Instant.now().plus(ttlDays, ChronoUnit.DAYS)));
        return new Enrollment(terminal, rawToken, assigned);
    }

    @Transactional(readOnly = true)
    public List<TerminalView> list() {
        return terminals.findAllByOrderByCreatedAtDesc().stream().map(t -> {
            StaffUser assigned = users.findById(t.getAssignedStaffUserId()).orElse(null);
            return new TerminalView(t, assigned);
        }).toList();
    }

    @Transactional
    public boolean revoke(UUID id) {
        TrustedTerminal terminal = terminals.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Terminal not found"));
        if (terminal.isRevoked()) return false;
        terminal.revoke(Instant.now());
        terminals.save(terminal);
        return true;
    }

    @Transactional
    public Optional<StaffUser> authenticate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return Optional.empty();
        Optional<TrustedTerminal> found = terminals.findByTokenHashAndRevokedAtIsNull(hash(rawToken));
        if (found.isEmpty()) return Optional.empty();
        TrustedTerminal terminal = found.get();
        if (!terminal.getExpiresAt().isAfter(Instant.now())) return Optional.empty();
        Optional<StaffUser> assigned = users.findById(terminal.getAssignedStaffUserId())
            .filter(u -> u.isActive() && (u.getRole() == StaffRole.STAFF || u.getRole() == StaffRole.MANAGER));
        if (assigned.isEmpty()) return Optional.empty();
        terminal.markUsed(Instant.now());
        terminals.save(terminal);
        return assigned;
    }

    @Transactional
    public Optional<TrustedTerminal> findCurrent(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return Optional.empty();
        return terminals.findByTokenHashAndRevokedAtIsNull(hash(rawToken))
            .filter(terminal -> terminal.getExpiresAt().isAfter(Instant.now()));
    }

    @Transactional
    public void revokeCurrent(String rawToken) {
        findCurrent(rawToken).ifPresent(t -> { t.revoke(Instant.now()); terminals.save(t); });
    }

    public static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    public record Enrollment(TrustedTerminal terminal, String rawToken, StaffUser assignedUser) {}
    public record TerminalView(TrustedTerminal terminal, StaffUser assignedUser) {}
}