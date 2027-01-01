package com.aicafe.finance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import java.time.LocalDate;
import java.util.UUID;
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
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class PayableReconciliationHistoryIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired PayableReconciliationSnapshotRepository snapshots;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        snapshots.deleteAll();
        users.saveAndFlush(new StaffUser("payable-history-manager",
            encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    @Test
    void capturedSnapshotCanBeListedAndReadWithoutRecalculatingHistoricalResults() throws Exception {
        String date = LocalDate.now(java.time.ZoneOffset.UTC).toString();
        MvcResult captured = mvc.perform(post("/api/v1/staff/finance/accounting/payables/reconciliation/snapshots")
                .param("asOfDate", date)
                .with(user("payable-history-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.asOfDate").value(date))
            .andExpect(jsonPath("$.capturedBy").value("payable-history-manager"))
            .andExpect(jsonPath("$.reconciliation.asOfDate").value(date))
            .andExpect(jsonPath("$.reconciliation.currencies").isArray())
            .andReturn();

        UUID id = UUID.fromString(mapper.readTree(captured.getResponse().getContentAsString()).path("id").asText());

        mvc.perform(get("/api/v1/staff/finance/accounting/payables/reconciliation/snapshots")
                .with(user("payable-history-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(id.toString()))
            .andExpect(jsonPath("$[0].asOfDate").value(date));

        mvc.perform(get("/api/v1/staff/finance/accounting/payables/reconciliation/snapshots/" + id)
                .with(user("payable-history-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(id.toString()))
            .andExpect(jsonPath("$.reconciliation.accountingBasis").isNotEmpty());

        mvc.perform(get("/api/v1/staff/finance/accounting/payables/reconciliation/snapshots/" + UUID.randomUUID())
                .with(user("payable-history-manager").roles("MANAGER")))
            .andExpect(status().isNotFound());
    }
}
