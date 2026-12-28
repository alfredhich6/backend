package com.aicafe.setup;

import com.aicafe.staff.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InitialManagerSetupService {
    private static final long SETUP_LOCK_KEY = 4706065820937481543L;
    private final StaffUserRepository users;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;

    public InitialManagerSetupService(StaffUserRepository users, JdbcTemplate jdbc, PasswordEncoder encoder) {
        this.users = users; this.jdbc = jdbc; this.encoder = encoder;
    }

    @Transactional(readOnly = true)
    public boolean isSetupComplete() { return users.existsByRole(StaffRole.MANAGER); }

    @Transactional
    public void createInitialManager(String suppliedUsername, String rawPassword) {
        // Transaction-scoped PostgreSQL advisory lock serializes requests across app instances.
        jdbc.execute("SELECT pg_advisory_xact_lock(" + SETUP_LOCK_KEY + ")");
        if (users.existsByRole(StaffRole.MANAGER))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Initial setup has already been completed");
        String username = suppliedUsername.toLowerCase(Locale.ROOT);
        if (users.findByUsernameIgnoreCase(username).isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username is already in use");
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password is too long");
        try {
            users.saveAndFlush(new StaffUser(username, encoder.encode(rawPassword), StaffRole.MANAGER));
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Initial setup could not be completed");
        }
    }
}
