package com.aicafe.system;

import com.aicafe.DatabaseTestData;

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

    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("barista", encoder.encode("another-strong-password"), StaffRole.STAFF));
        jdbc.update("""
            UPDATE cafe_profile SET display_name = 'AI Café', tagline = 'Good food. Good company.',
                contact_email = NULL, contact_phone = NULL, address = NULL, allow_customer_orders = TRUE WHERE id = 1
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
                {"displayName":"Corner Café","tagline":"Fresh every day","contactEmail":"","contactPhone":"","address":"","allowCustomerOrders":true}
                """))
            .andExpect(status().isForbidden());
    }

    @Test
    void managerCanUpdateAndReadPersistedCafeProfile() throws Exception {
        mvc.perform(put("/api/v1/staff/settings").with(user("owner").roles("MANAGER")).with(csrf())
            .contentType("application/json")
            .content("""
                {"displayName":"Corner Café","tagline":"Fresh coffee, kind people",
                 "contactEmail":"hello@example.com","contactPhone":"+49 221 123456","address":"Main Street 4","allowCustomerOrders":false}
                """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Corner Café"))
            .andExpect(jsonPath("$.contactEmail").value("hello@example.com"))
            .andExpect(jsonPath("$.allowCustomerOrders").value(false));

        mvc.perform(get("/api/v1/system/profile"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Corner Café"))
            .andExpect(jsonPath("$.tagline").value("Fresh coffee, kind people"))
            .andExpect(jsonPath("$.contactPhone").value("+49 221 123456"))
            .andExpect(jsonPath("$.address").value("Main Street 4"))
            .andExpect(jsonPath("$.allowCustomerOrders").value(false))
            .andExpect(jsonPath("$.updatedAt").exists());
    }

    @Test
    void rejectsInvalidProfileFields() throws Exception {
        mvc.perform(put("/api/v1/staff/settings").with(user("owner").roles("MANAGER")).with(csrf())
            .contentType("application/json")
            .content("""
                {"displayName":" ","tagline":"A tagline","contactEmail":"not-an-email",
                 "contactPhone":"","address":"","allowCustomerOrders":true}
                """))
            .andExpect(status().isBadRequest());
    }
}
