package com.aicafe.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import java.sql.Timestamp;
import java.time.Instant;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class TrustedTerminalIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        DatabaseTestData.clear(jdbc);
    }

    private StaffUser manager() {
        return users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    private StaffUser staff() {
        return users.saveAndFlush(new StaffUser("barista", encoder.encode("a-strong-password-123"), StaffRole.STAFF));
    }

    private Cookie enroll(StaffUser manager, StaffUser assigned) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/terminals")
                .with(user(manager.getUsername()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"Front counter\",\"assignedStaffUserId\":\"" + assigned.getId() + "\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.assignedUsername").value(assigned.getUsername()))
            .andExpect(jsonPath("$.assignedRole").value(assigned.getRole().name()))
            .andExpect(jsonPath("$.rawToken").doesNotExist())
            .andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).isNotNull().contains("HttpOnly").contains("SameSite=Lax").contains("Path=/api/v1/staff");
        String prefix = TrustedTerminalAuthenticationFilter.COOKIE_NAME + "=";
        assertThat(setCookie).startsWith(prefix);
        String rawToken = setCookie.substring(prefix.length(), setCookie.indexOf(';'));
        return new Cookie(TrustedTerminalAuthenticationFilter.COOKIE_NAME, rawToken);
    }

    @Test
    void anonymousAndStaffCannotEnrollOrManageTerminals() throws Exception {
        mvc.perform(post("/api/v1/staff/terminals").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"Counter\",\"assignedStaffUserId\":\"" + UUID.randomUUID() + "\"}"))
            .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/staff/terminals").with(user("barista").roles("STAFF")))
            .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/staff/terminals").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"Counter\",\"assignedStaffUserId\":\"" + UUID.randomUUID() + "\"}"))
            .andExpect(status().isForbidden());
    }

    @Test
    void managerCanEnrollOnlyExistingActiveAccountAndTokenIsHashed() throws Exception {
        StaffUser owner = manager();
        StaffUser barista = staff();
        Cookie cookie = enroll(owner, barista);
        String rawToken = cookie.getValue();
        String storedHash = jdbc.queryForObject("SELECT token_hash FROM trusted_terminals", String.class);

        assertThat(storedHash).isEqualTo(TrustedTerminalService.hash(rawToken));
        assertThat(storedHash).isNotEqualTo(rawToken);
        mvc.perform(get("/api/v1/staff/orders").cookie(cookie))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/staff/users").cookie(cookie))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff/terminals/current").cookie(cookie))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value("barista"))
            .andExpect(jsonPath("$.role").value("STAFF"))
            .andExpect(jsonPath("$.authorized").value(true));
    }

    @Test
    void managerRevocationBlocksNextRequestEvenWithTerminalCookie() throws Exception {
        StaffUser owner = manager();
        StaffUser barista = staff();
        Cookie cookie = enroll(owner, barista);
        String terminalJson = mvc.perform(get("/api/v1/staff/terminals").with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(new ObjectMapper().readTree(terminalJson).get(0).get("id").asText());

        mvc.perform(delete("/api/v1/staff/terminals/" + id)
                .with(user("owner").roles("MANAGER")).with(csrf()))
            .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/staff/orders").cookie(cookie))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void deactivatingAssignedAccountBlocksNextRequest() throws Exception {
        StaffUser owner = manager();
        StaffUser barista = staff();
        Cookie cookie = enroll(owner, barista);

        mvc.perform(patch("/api/v1/staff/users/" + barista.getId() + "/active")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
            .andExpect(status().isOk());

        mvc.perform(get("/api/v1/staff/orders").cookie(cookie))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTerminalCookieIsRejected() throws Exception {
        StaffUser owner = manager();
        StaffUser barista = staff();
        Cookie cookie = enroll(owner, barista);
        jdbc.update("UPDATE trusted_terminals SET expires_at = ? WHERE token_hash = ?",
            Timestamp.from(Instant.parse("1970-01-01T00:00:00Z")), TrustedTerminalService.hash(cookie.getValue()));

        mvc.perform(get("/api/v1/staff/orders").cookie(cookie))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void inactiveOrMissingAccountCannotBeAssigned() throws Exception {
        StaffUser owner = manager();
        StaffUser barista = staff();
        barista.setActive(false);
        users.saveAndFlush(barista);

        mvc.perform(post("/api/v1/staff/terminals").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"Counter\",\"assignedStaffUserId\":\"" + barista.getId() + "\"}"))
            .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/staff/terminals").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"Counter\",\"assignedStaffUserId\":\"" + UUID.randomUUID() + "\"}"))
            .andExpect(status().isBadRequest());
    }
}