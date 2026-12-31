package com.aicafe.finance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

@SpringBootTest
@AutoConfigureMockMvc
class AccountingLedgerIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach void setup(){
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("ledger-manager",encoder.encode("a-strong-password-123"),StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("ledger-staff",encoder.encode("another-strong-password"),StaffRole.STAFF));
    }

    @Test void managerCanCreatePostAndReverseBalancedJournalWithoutChangingOriginal() throws Exception {
        MvcResult cash=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"1000\",\"name\":\"Cash\",\"type\":\"ASSET\",\"currency\":\"EUR\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.normalBalance").value("DEBIT")).andReturn();
        MvcResult equity=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"3000\",\"name\":\"Opening Equity\",\"type\":\"EQUITY\",\"currency\":\"EUR\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.normalBalance").value("CREDIT")).andReturn();
        String cashId=mapper.readTree(cash.getResponse().getContentAsString()).get("id").asText();
        String equityId=mapper.readTree(equity.getResponse().getContentAsString()).get("id").asText();
        UUID requestId=UUID.randomUUID();
        String draft="{\"effectiveDate\":\"2026-12-31\",\"currency\":\"EUR\",\"description\":\"Opening cash balance\",\"sourceType\":\"OPENING_BALANCE\",\"sourceReference\":\"OWNER-OPENING-001\",\"requestId\":\""+requestId+"\",\"lines\":[{\"accountId\":\""+cashId+"\",\"description\":\"Cash on hand\",\"debit\":100.00,\"credit\":0},{\"accountId\":\""+equityId+"\",\"description\":\"Opening equity\",\"debit\":0,\"credit\":100.00}]}";
        MvcResult created=mvc.perform(post("/api/v1/staff/finance/accounting/journals").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(draft))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.lines.length()").value(2)).andReturn();
        String journalId=mapper.readTree(created.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(post("/api/v1/staff/finance/accounting/journals/"+journalId+"/post").with(user("ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED")).andExpect(jsonPath("$.postedBy").value("ledger-manager"));
        mvc.perform(post("/api/v1/staff/finance/accounting/journals/"+journalId+"/post").with(user("ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        UUID reversalRequest=UUID.randomUUID();
        mvc.perform(post("/api/v1/staff/finance/accounting/journals/"+journalId+"/reverse").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\""+reversalRequest+"\",\"effectiveDate\":\"2026-12-31\",\"reason\":\"Correct opening balance\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED")).andExpect(jsonPath("$.reversalOfId").value(journalId))
            .andExpect(jsonPath("$.lines[0].debit").value(0.0)).andExpect(jsonPath("$.lines[0].credit").value(100.0));
        mvc.perform(get("/api/v1/staff/finance/accounting/journals").param("fromDate","2026-12-01").param("toDate","2026-12-31")
            .with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(post("/api/v1/staff/finance/accounting/journals/"+journalId+"/reverse").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\""+UUID.randomUUID()+"\",\"effectiveDate\":\"2026-12-31\",\"reason\":\"Second reversal\"}"))
            .andExpect(status().isConflict());
    }

    @Test void rejectsUnbalancedJournalsAndPreventsStaffAccess() throws Exception {
        mvc.perform(get("/api/v1/staff/finance/accounting/accounts").with(user("ledger-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
        MvcResult cash=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"1010\",\"name\":\"Cash\",\"type\":\"ASSET\"}"))
            .andExpect(status().isCreated()).andReturn();
        String id=mapper.readTree(cash.getResponse().getContentAsString()).get("id").asText();
        String body="{\"effectiveDate\":\"2026-12-31\",\"currency\":\"EUR\",\"description\":\"Unbalanced\",\"sourceType\":\"MANUAL\",\"requestId\":\""+UUID.randomUUID()+"\",\"lines\":[{\"accountId\":\""+id+"\",\"debit\":10.00,\"credit\":0},{\"accountId\":\""+id+"\",\"debit\":0,\"credit\":9.00}]}";
        mvc.perform(post("/api/v1/staff/finance/accounting/journals").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    }
}
