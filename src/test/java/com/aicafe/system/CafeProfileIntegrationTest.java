package com.aicafe.system;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class CafeProfileIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv().getOrDefault("TEST_DATABASE_URL",
            "jdbc:postgresql://localhost:5432/aicafe_test"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "cafe_test"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "cafe_test"));
    }

    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE TABLE staff_users CASCADE");
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("barista", encoder.encode("another-strong-password"), StaffRole.STAFF));
        jdbc.update("""
            UPDATE cafe_profile SET display_name = 'AI Café', tagline = 'Good food. Good company.',
                contact_email = NULL, contact_phone = NULL, address = NULL WHERE id = 1
            """);
    }

    @Test
    void exposesOnlyThePublicCafeProfileWithoutAuthentication() throws Exception {
        mvc.perform(get("/api/v1/system/profile"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("AI Café"))
            .andExpect(jsonPath("$.tagline").value("Good food. Good company."));
    }

    @Test
    void staffCannotReadOrChangeManagerSettings() throws Exception {
        mvc.perform(get("/api/v1/staff/settings").with(user("barista").roles("STAFF")))
            .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/staff/settings").with(user("barista").roles("STAFF")).with(csrf())
            .contentType("application/json")
            .content("""
                {"displayName":"Corner Café","tagline":"Fresh every day","contactEmail":"","contactPhone":"","address":""}
                """))
            .andExpect(status().isForbidden());
    }

    @Test
    void managerCanUpdateAndReadPersistedCafeProfile() throws Exception {
        mvc.perform(put("/api/v1/staff/settings").with(user("owner").roles("MANAGER")).with(csrf())
            .contentType("application/json")
            .content("""
                {"displayName":"Corner Café","tagline":"Fresh coffee, kind people",
                 "contactEmail":"hello@example.com","contactPhone":"+49 221 123456","address":"Main Street 4"}
                """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Corner Café"))
            .andExpect(jsonPath("$.contactEmail").value("hello@example.com"));

        mvc.perform(get("/api/v1/system/profile"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Corner Café"))
            .andExpect(jsonPath("$.tagline").value("Fresh coffee, kind people"))
            .andExpect(jsonPath("$.contactPhone").value("+49 221 123456"))
            .andExpect(jsonPath("$.address").value("Main Street 4"))
            .andExpect(jsonPath("$.updatedAt").exists());
    }

    @Test
    void rejectsInvalidProfileFields() throws Exception {
        mvc.perform(put("/api/v1/staff/settings").with(user("owner").roles("MANAGER")).with(csrf())
            .contentType("application/json")
            .content("""
                {"displayName":" ","tagline":"A tagline","contactEmail":"not-an-email",
                 "contactPhone":"","address":""}
                """))
            .andExpect(status().isBadRequest());
    }
}
