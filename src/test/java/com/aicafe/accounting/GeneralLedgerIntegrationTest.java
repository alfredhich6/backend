package com.aicafe.accounting;

import com.aicafe.DatabaseTestData;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class GeneralLedgerIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("ledger-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("ledger-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void postsBalancedJournalIdempotentlyAndReportsCurrencySeparatedTrialBalance() throws Exception {
        String cash = createAccount("1000", "Cash", "ASSET");
        String equity = createAccount("3000", "Opening equity", "EQUITY");
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String body = journalBody("opening-eur-001", today, "EUR", cash, equity, "1000.00");
        MvcResult first = mvc.perform(post("/api/v1/staff/accounting/journals")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.currency").value("EUR"))
            .andExpect(jsonPath("$.totalDebits").value(1000.00))
            .andExpect(jsonPath("$.totalCredits").value(1000.00))
            .andExpect(jsonPath("$.lines.length()").value(2))
            .andReturn();
        String journalId = mapper.readTree(first.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(post("/api/v1/staff/accounting/journals")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(journalId));

        mvc.perform(post("/api/v1/staff/accounting/journals")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(journalBody("opening-eur-001", today, "EUR", cash, equity, "1100.00")))
            .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/staff/accounting/journals")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(journalBody("opening-usd-001", today, "USD", cash, equity, "200.00")))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/accounting/trial-balance")
                .param("asOfDate", today.toString()).with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.journalCount").value(2))
            .andExpect(jsonPath("$.currencies.length()").value(2))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].totalDebitBalances").value(1000.00))
            .andExpect(jsonPath("$.currencies[0].totalCreditBalances").value(1000.00))
            .andExpect(jsonPath("$.currencies[0].balanced").value(true))
            .andExpect(jsonPath("$.currencies[1].currency").value("USD"))
            .andExpect(jsonPath("$.currencies[1].totalDebitBalances").value(200.00))
            .andExpect(jsonPath("$.reportingNotes").value(org.hamcrest.Matchers.containsString("not automatically posted")));
    }

    @Test
    void reversesPostedJournalWithImmutableCompensatingEntry() throws Exception {
        String cash = createAccount("1000", "Cash", "ASSET");
        String equity = createAccount("3000", "Opening equity", "EQUITY");
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        MvcResult originalResult = mvc.perform(post("/api/v1/staff/accounting/journals")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(journalBody("opening-reverse-001", today, "EUR", cash, equity, "250.00")))
            .andExpect(status().isCreated()).andReturn();
        String originalId = mapper.readTree(originalResult.getResponse().getContentAsString()).get("id").asText();

        String reversalBody = """
            {"requestKey":"reverse-001","reversalDate":"%s","reason":"Correct the original opening entry"}
            """.formatted(today.plusDays(1));
        MvcResult reversalResult = mvc.perform(post("/api/v1/staff/accounting/journals/" + originalId + "/reverse")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(reversalBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.reversalOfId").value(originalId))
            .andExpect(jsonPath("$.totalDebits").value(250.00))
            .andExpect(jsonPath("$.totalCredits").value(250.00))
            .andExpect(jsonPath("$.lines[0].debitAmount").value(0.00))
            .andExpect(jsonPath("$.lines[0].creditAmount").value(250.00))
            .andReturn();
        String reversalId = mapper.readTree(reversalResult.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(post("/api/v1/staff/accounting/journals/" + originalId + "/reverse")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(reversalBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(reversalId));

        mvc.perform(post("/api/v1/staff/accounting/journals/" + originalId + "/reverse")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestKey":"reverse-002","reversalDate":"%s","reason":"Second reversal attempt"}
                    """.formatted(today.plusDays(1))))
            .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/staff/accounting/trial-balance")
                .param("asOfDate", today.plusDays(1).toString()).with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies[0].totalDebitBalances").value(0.00))
            .andExpect(jsonPath("$.currencies[0].totalCreditBalances").value(0.00));
    }

    @Test
    void rejectsUnbalancedJournalsInactiveAccountsAndAccountTypeChangesAfterPosting() throws Exception {
        String cash = createAccount("1000", "Cash", "ASSET");
        String equity = createAccount("3000", "Opening equity", "EQUITY");
        String expense = createAccount("6000", "Utilities", "EXPENSE");
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        mvc.perform(post("/api/v1/staff/accounting/journals")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestKey":"bad-balance","entryDate":"%s","currency":"EUR","description":"Bad entry","reason":"Test","lines":[
                      {"accountId":"%s","debitAmount":100.00,"creditAmount":0.00},
                      {"accountId":"%s","debitAmount":0.00,"creditAmount":90.00}]}
                    """.formatted(today, cash, equity)))
            .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/staff/accounting/journals")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(journalBody("valid-before-deactivate", today, "EUR", cash, equity, "100.00")))
            .andExpect(status().isCreated());

        mvc.perform(put("/api/v1/staff/accounting/accounts/" + cash)
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"accountCode":"1000","name":"Cash","description":null,"accountType":"REVENUE"}
                    """))
            .andExpect(status().isConflict());

        mvc.perform(patch("/api/v1/staff/accounting/accounts/" + expense + "/active")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mvc.perform(post("/api/v1/staff/accounting/journals")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestKey":"inactive-account-journal","entryDate":"%s","currency":"EUR","description":"Inactive account","reason":"Test","lines":[
                      {"accountId":"%s","debitAmount":20.00,"creditAmount":0.00},
                      {"accountId":"%s","debitAmount":0.00,"creditAmount":20.00}]}
                    """.formatted(today, expense, equity)))
            .andExpect(status().isConflict());
    }

    @Test
    void accountingEndpointsAreManagerOnly() throws Exception {
        mvc.perform(get("/api/v1/staff/accounting/accounts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/staff/accounting/accounts").with(user("ledger-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff/accounting/accounts").with(user("ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk());
    }

    private String createAccount(String code, String name, String type) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/accounting/accounts")
                .with(user("ledger-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"accountCode":"%s","name":"%s","description":null,"accountType":"%s"}
                    """.formatted(code, name, type)))
            .andExpect(status().isCreated()).andReturn();
        JsonNode node = mapper.readTree(result.getResponse().getContentAsString());
        return node.get("id").asText();
    }

    private String journalBody(String requestKey, LocalDate date, String currency,
            String debitAccount, String creditAccount, String amount) {
        return """
            {"requestKey":"%s","entryDate":"%s","currency":"%s","description":"Opening balance entry","reason":"Documented opening balance","reference":"OPENING-001","lines":[
              {"accountId":"%s","description":"Debit line","debitAmount":%s,"creditAmount":0.00},
              {"accountId":"%s","description":"Credit line","debitAmount":0.00,"creditAmount":%s}]}
            """.formatted(requestKey, date, currency, debitAccount, amount, creditAccount, amount);
    }
}
