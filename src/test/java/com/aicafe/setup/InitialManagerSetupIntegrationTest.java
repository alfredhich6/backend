package com.aicafe.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.staff.*;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class InitialManagerSetupIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv().getOrDefault("TEST_DATABASE_URL",
            "jdbc:postgresql://localhost:5432/aicafe_test"));
        r.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "cafe_test"));
        r.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "cafe_test"));
    }

    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void clean() { jdbc.execute("TRUNCATE TABLE staff_users"); jdbc.execute("DELETE FROM cafe_setup_state"); }

    @Test void statusReportsRequiredAndCompleteWithoutStaffDetails() throws Exception {
        mvc.perform(get("/api/v1/setup/status")).andExpect(status().isOk())
            .andExpect(jsonPath("$.setupRequired").value(true))
            .andExpect(jsonPath("$.username").doesNotExist());
        create("owner", "correct-horse-battery-1").andExpect(status().isCreated());
        mvc.perform(get("/api/v1/setup/status")).andExpect(status().isOk())
            .andExpect(jsonPath("$.setupRequired").value(false))
            .andExpect(jsonPath("$.username").doesNotExist());
    }

    @Test void createsManagerWithServerAssignedRoleAndBcryptHash() throws Exception {
        create("Owner_1", "correct-horse-battery-1").andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("created"))
            .andExpect(jsonPath("$.passwordHash").doesNotExist())
            .andExpect(jsonPath("$.role").doesNotExist());
        StaffUser manager = users.findByUsernameIgnoreCase("owner_1").orElseThrow();
        assertThat(manager.getRole()).isEqualTo(StaffRole.MANAGER);
        String hash = jdbc.queryForObject("SELECT password_hash FROM staff_users WHERE username='owner_1'", String.class);
        assertThat(hash).isNotEqualTo("correct-horse-battery-1");
        assertThat(encoder.matches("correct-horse-battery-1", hash)).isTrue();
    }

    @Test void rejectsNonLocalRequests() throws Exception {
        mvc.perform(post("/api/v1/setup/manager").with(csrf())
            .with(req -> { req.setRemoteAddr("192.0.2.10"); return req; })
            .header("X-Forwarded-For", "127.0.0.1").header("Forwarded", "for=127.0.0.1")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"owner\",\"password\":\"correct-horse-battery-1\"}"))
            .andExpect(status().isForbidden());
        assertThat(users.existsByRole(StaffRole.MANAGER)).isFalse();
    }

    @Test void rejectsRepeatSetup() throws Exception {
        create("owner", "correct-horse-battery-1").andExpect(status().isCreated());
        create("owner2", "another-correct-password").andExpect(status().isConflict());
        assertThat(users.count()).isEqualTo(1);
    }

    @Test void setupCannotBeRepeatedEvenIfManagerRowIsRemoved() throws Exception {
        create("owner", "correct-horse-battery-1").andExpect(status().isCreated());
        users.deleteAll();
        mvc.perform(get("/api/v1/setup/status")).andExpect(status().isOk())
            .andExpect(jsonPath("$.setupRequired").value(false));
        create("owner2", "another-correct-password").andExpect(status().isConflict());
    }

    @Test void rejectsCaseInsensitiveDuplicateUsername() throws Exception {
        users.saveAndFlush(new StaffUser("barista", encoder.encode("a-long-password"), StaffRole.STAFF));
        create("BARISTA", "correct-horse-battery-1").andExpect(status().isConflict());
        assertThat(users.existsByRole(StaffRole.MANAGER)).isFalse();
    }

    @Test void concurrentRequestsCannotCreateTwoManagers() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> results = List.of(
                pool.submit(() -> attempt("owner_a", "correct-horse-battery-1")),
                pool.submit(() -> attempt("owner_b", "another-correct-password")));
            long successes = 0;
            for (Future<Boolean> result : results) if (result.get(45, TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1);
            assertThat(users.count()).isEqualTo(1);
            assertThat(users.existsByRole(StaffRole.MANAGER)).isTrue();
        } finally { pool.shutdownNow(); }
    }

    @Test void staffManagementRoutesRequireManagerRole() throws Exception {
        mvc.perform(get("/api/v1/staff/security-check").with(user("barista").roles("STAFF")))
            .andExpect(status().isForbidden());
        // The authorization rule checks the persisted account, not just authorities
        // injected into the mock session.
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        mvc.perform(get("/api/v1/staff/security-check").with(user("owner").roles("MANAGER")))
            .andExpect(status().isNotFound());
    }

    @Test void setupPostRequiresCsrfToken() throws Exception {
        mvc.perform(post("/api/v1/setup/manager").contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"owner\",\"password\":\"correct-horse-battery-1\"}"))
            .andExpect(status().isForbidden());
        assertThat(users.existsByRole(StaffRole.MANAGER)).isFalse();
    }

    @Test void corsHeadersArePresentOnPublicAndUnauthorizedApiResponses() throws Exception {
        mvc.perform(get("/api/v1/menu/categories").header("Origin", "http://localhost:5173"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        mvc.perform(get("/api/v1/staff/orders").header("Origin", "http://localhost:5173"))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test void corsPreflightAllowsSessionAndCsrfHeaders() throws Exception {
        mvc.perform(options("/api/v1/staff/orders")
            .header("Origin", "http://localhost:5173")
            .header("Access-Control-Request-Method", "PATCH")
            .header("Access-Control-Request-Headers", "content-type,x-csrf-token"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test void publicMenuReadRemainsUnauthenticated() throws Exception {
        mvc.perform(get("/api/v1/menu/categories")).andExpect(status().isOk());
    }

    @Test void invalidInputIsRejected() throws Exception {
        create("x", "short").andExpect(status().isBadRequest());
        assertThat(users.count()).isZero();
    }

    private ResultActions create(String username, String password) throws Exception {
        return mvc.perform(post("/api/v1/setup/manager").with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
    }

    private boolean attempt(String username, String password) throws Exception {
        try { create(username, password).andExpect(status().isCreated()); return true; }
        catch (AssertionError expectedConflict) { return false; }
    }
}
