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

    @Test void managerCanCreateVersionedAccountMappingsWithIdempotentRetries() throws Exception {
        MvcResult revenue=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"4000\",\"name\":\"Sales Revenue\",\"type\":\"REVENUE\"}"))
            .andExpect(status().isCreated()).andReturn();
        MvcResult revenueAlt=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"4010\",\"name\":\"Other Revenue\",\"type\":\"REVENUE\"}"))
            .andExpect(status().isCreated()).andReturn();
        String accountId=mapper.readTree(revenue.getResponse().getContentAsString()).get("id").asText();
        String secondAccountId=mapper.readTree(revenueAlt.getResponse().getContentAsString()).get("id").asText();
        String firstDate=java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
        String secondDate=java.time.LocalDate.now(java.time.ZoneOffset.UTC).plusDays(1).toString();
        UUID requestId=UUID.randomUUID();
        String body="{\"mappingKey\":\"SALES_REVENUE\",\"accountId\":\""+accountId+"\",\"effectiveFrom\":\""+firstDate+"\",\"reason\":\"Initial revenue mapping\",\"requestId\":\""+requestId+"\"}";
        MvcResult created=mvc.perform(post("/api/v1/staff/finance/accounting/mappings").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.mappingKey").value("SALES_REVENUE")).andReturn();
        String mappingId=mapper.readTree(created.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(post("/api/v1/staff/finance/accounting/mappings").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(mappingId));
        mvc.perform(post("/api/v1/staff/finance/accounting/mappings").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"mappingKey\":\"SALES_REVENUE\",\"accountId\":\""+secondAccountId+"\",\"effectiveFrom\":\""+secondDate+"\",\"reason\":\"Updated revenue mapping\",\"requestId\":\""+UUID.randomUUID()+"\"}"))
            .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/staff/finance/accounting/mappings").with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/staff/finance/accounting/mappings/current").param("asOf",secondDate).with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].accountId").value(secondAccountId));
        mvc.perform(get("/api/v1/staff/finance/accounting/mappings/current").param("asOf",firstDate).with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].accountId").value(accountId));
        mvc.perform(post("/api/v1/staff/finance/accounting/accounts/"+accountId+"/deactivate").with(user("ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/staff/finance/accounting/mapping-keys").with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.mappingKey=='SALES_REVENUE')].requiredAccountType").value(org.hamcrest.Matchers.contains("REVENUE")));
        mvc.perform(get("/api/v1/staff/finance/accounting/mappings").with(user("ledger-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
    }

    @Test void managerCanPostOneBalancedOpeningBalanceBatchPerCurrency() throws Exception {
        MvcResult cash=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"1000\",\"name\":\"Cash\",\"type\":\"ASSET\"}"))
            .andExpect(status().isCreated()).andReturn();
        MvcResult equity=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"3000\",\"name\":\"Opening Balance Equity\",\"type\":\"EQUITY\"}"))
            .andExpect(status().isCreated()).andReturn();
        String cashId=mapper.readTree(cash.getResponse().getContentAsString()).get("id").asText();
        String equityId=mapper.readTree(equity.getResponse().getContentAsString()).get("id").asText();
        String effectiveDate=java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
        UUID requestId=UUID.randomUUID();
        String body="{\"effectiveDate\":\""+effectiveDate+"\",\"currency\":\"EUR\",\"evidence\":\"Owner verified opening cash count\",\"requestId\":\""+requestId+"\",\"offsetAccountId\":\""+equityId+"\",\"lines\":[{\"accountId\":\""+cashId+"\",\"description\":\"Cash on hand\",\"debit\":125.50,\"credit\":0}]}";
        MvcResult created=mvc.perform(post("/api/v1/staff/finance/accounting/opening-balances").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.currency").value("EUR")).andReturn();
        String batchId=mapper.readTree(created.getResponse().getContentAsString()).get("id").asText();
        String journalId=mapper.readTree(created.getResponse().getContentAsString()).get("journalEntryId").asText();
        mvc.perform(post("/api/v1/staff/finance/accounting/opening-balances").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(batchId));
        mvc.perform(get("/api/v1/staff/finance/accounting/journals").param("fromDate",effectiveDate).param("toDate",effectiveDate)
            .with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(journalId)).andExpect(jsonPath("$[0].status").value("POSTED"))
            .andExpect(jsonPath("$[0].lines.length()").value(2))
            .andExpect(jsonPath("$[0].lines[0].debit").value(125.50))
            .andExpect(jsonPath("$[0].lines[1].credit").value(125.50));
        mvc.perform(get("/api/v1/staff/finance/accounting/opening-balances").with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(post("/api/v1/staff/finance/accounting/opening-balances").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body.replace(requestId.toString(),UUID.randomUUID().toString())))
            .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/staff/finance/accounting/opening-balances").with(user("ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"effectiveDate\":\""+effectiveDate+"\",\"currency\":\"GBP\",\"evidence\":\"Unbalanced trial\",\"requestId\":\""+UUID.randomUUID()+"\",\"lines\":[{\"accountId\":\""+cashId+"\",\"debit\":10,\"credit\":0}]}"))
            .andExpect(status().isBadRequest());
    }
    @Test void trialBalanceUsesPostedJournalsOnlySeparatesCurrenciesAndHonoursAsOfDate() throws Exception {
        String manager="ledger-manager";
        MvcResult cash=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user(manager).roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"1000\",\"name\":\"Cash\",\"type\":\"ASSET\"}"))
            .andExpect(status().isCreated()).andReturn();
        MvcResult equity=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user(manager).roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"3000\",\"name\":\"Equity\",\"type\":\"EQUITY\"}"))
            .andExpect(status().isCreated()).andReturn();
        String cashId=mapper.readTree(cash.getResponse().getContentAsString()).path("id").asText();
        String equityId=mapper.readTree(equity.getResponse().getContentAsString()).path("id").asText();
        java.time.LocalDate today=java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        java.time.LocalDate tomorrow=today.plusDays(1);

        String eur="{\"effectiveDate\":\""+today+"\",\"currency\":\"EUR\",\"description\":\"EUR opening\",\"sourceType\":\"MANUAL\",\"requestId\":\""+UUID.randomUUID()+"\",\"lines\":[{\"accountId\":\""+cashId+"\",\"debit\":100,\"credit\":0},{\"accountId\":\""+equityId+"\",\"debit\":0,\"credit\":100}]}";
        MvcResult eurDraft=mvc.perform(post("/api/v1/staff/finance/accounting/journals").with(user(manager).roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(eur)).andExpect(status().isCreated()).andReturn();
        String eurId=mapper.readTree(eurDraft.getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post("/api/v1/staff/finance/accounting/journals/"+eurId+"/post").with(user(manager).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());

        String usd="{\"effectiveDate\":\""+today+"\",\"currency\":\"USD\",\"description\":\"USD opening\",\"sourceType\":\"MANUAL\",\"requestId\":\""+UUID.randomUUID()+"\",\"lines\":[{\"accountId\":\""+cashId+"\",\"debit\":20,\"credit\":0},{\"accountId\":\""+equityId+"\",\"debit\":0,\"credit\":20}]}";
        MvcResult usdDraft=mvc.perform(post("/api/v1/staff/finance/accounting/journals").with(user(manager).roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(usd)).andExpect(status().isCreated()).andReturn();
        String usdId=mapper.readTree(usdDraft.getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post("/api/v1/staff/finance/accounting/journals/"+usdId+"/post").with(user(manager).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());

        String future="{\"effectiveDate\":\""+tomorrow+"\",\"currency\":\"GBP\",\"description\":\"Future posting\",\"sourceType\":\"MANUAL\",\"requestId\":\""+UUID.randomUUID()+"\",\"lines\":[{\"accountId\":\""+cashId+"\",\"debit\":7,\"credit\":0},{\"accountId\":\""+equityId+"\",\"debit\":0,\"credit\":7}]}";
        MvcResult futureDraft=mvc.perform(post("/api/v1/staff/finance/accounting/journals").with(user(manager).roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(future)).andExpect(status().isCreated()).andReturn();
        String futureId=mapper.readTree(futureDraft.getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post("/api/v1/staff/finance/accounting/journals/"+futureId+"/post").with(user(manager).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());

        String unposted="{\"effectiveDate\":\""+today+"\",\"currency\":\"EUR\",\"description\":\"Unposted draft\",\"sourceType\":\"MANUAL\",\"requestId\":\""+UUID.randomUUID()+"\",\"lines\":[{\"accountId\":\""+cashId+"\",\"debit\":5,\"credit\":0},{\"accountId\":\""+equityId+"\",\"debit\":0,\"credit\":5}]}";
        mvc.perform(post("/api/v1/staff/finance/accounting/journals").with(user(manager).roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(unposted)).andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/finance/accounting/trial-balance").param("asOfDate",today.toString())
            .with(user(manager).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.asOfDate").value(today.toString()))
            .andExpect(jsonPath("$.currencies.length()").value(2))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].postedJournalCount").value(1))
            .andExpect(jsonPath("$.currencies[0].totalDebitBalances").value(100.00))
            .andExpect(jsonPath("$.currencies[0].totalCreditBalances").value(100.00))
            .andExpect(jsonPath("$.currencies[0].balanced").value(true))
            .andExpect(jsonPath("$.currencies[0].accounts[0].accountCode").value("1000"))
            .andExpect(jsonPath("$.currencies[0].accounts[0].debitBalance").value(100.00))
            .andExpect(jsonPath("$.currencies[0].accounts[1].accountCode").value("3000"))
            .andExpect(jsonPath("$.currencies[0].accounts[1].creditBalance").value(100.00))
            .andExpect(jsonPath("$.currencies[1].currency").value("USD"))
            .andExpect(jsonPath("$.currencies[1].totalDebitBalances").value(20.00))
            .andExpect(jsonPath("$.currencies[1].totalCreditBalances").value(20.00))
            .andExpect(jsonPath("$.currencies[1].balanced").value(true));
    }

}
