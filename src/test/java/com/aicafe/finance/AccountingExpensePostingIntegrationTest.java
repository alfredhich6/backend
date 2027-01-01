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
import java.time.LocalDate;
import java.time.ZoneOffset;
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
class AccountingExpensePostingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("expense-ledger-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    private String manager() { return "expense-ledger-manager"; }
    private String today() { return LocalDate.now(ZoneOffset.UTC).toString(); }

    private String account(String code, String name, String type) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/finance/accounting/accounts")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"type\":\"" + type + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).path("id").asText();
    }

    private void mapping(String key, String accountId) throws Exception {
        mvc.perform(post("/api/v1/staff/finance/accounting/mappings")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"mappingKey\":\"" + key + "\",\"accountId\":\"" + accountId
                + "\",\"effectiveFrom\":\"" + today() + "\",\"reason\":\"Expense posting integration test\","
                + "\"requestId\":\"" + UUID.randomUUID() + "\"}"))
            .andExpect(status().isCreated());
    }

    private String createExpense(String tax, String gross) throws Exception {
        return createExpense(tax, gross, null);
    }

    private String createExpense(String tax, String gross, String treatment) throws Exception {
        String treatmentField = treatment == null ? "" : ",\"taxTreatment\":\"" + treatment + "\"";
        String body = "{\"description\":\"Monthly café rent\",\"category\":\"RENT\","
            + "\"incurredDate\":\"" + today() + "\",\"dueDate\":\"" + today() + "\","
            + "\"currency\":\"EUR\",\"netAmount\":25.00,\"taxAmount\":" + tax
            + ",\"grossAmount\":" + gross + ",\"recurring\":true" + treatmentField + "}";
        MvcResult result = mvc.perform(post("/api/v1/staff/finance/expenses")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).path("id").asText();
    }

    private JsonNode postings() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode findPosting(JsonNode rows, String type) {
        for (JsonNode row : rows) if (type.equals(row.path("sourceType").asText())) return row;
        throw new AssertionError("Missing source posting " + type + ": " + rows);
    }

    private JsonNode journal(String id) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/staff/finance/accounting/journals")
            .param("fromDate", today()).param("toDate", today())
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk()).andReturn();
        for (JsonNode row : mapper.readTree(result.getResponse().getContentAsString())) {
            if (id.equals(row.path("id").asText())) return row;
        }
        throw new AssertionError("Missing journal " + id);
    }

    @Test void expenseBillAndPaymentPostOnceAndSupportSafeRetry() throws Exception {
        String expenseId = createExpense("0.00", "25.00");
        JsonNode billPosting = findPosting(postings(), "EXPENSE_BILL");
        org.junit.jupiter.api.Assertions.assertEquals(expenseId, billPosting.path("sourceReference").asText());
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED", billPosting.path("status").asText());

        String expenseAccount = account("6001", "Operating expenses", "EXPENSE");
        String payableAccount = account("2101", "Expense payable", "LIABILITY");
        String cashAccount = account("1001", "Cash", "ASSET");
        mapping("OPERATING_EXPENSES", expenseAccount);
        mapping("EXPENSE_PAYABLE", payableAccount);
        mapping("TENDER_CASH", cashAccount);

        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/" + billPosting.path("id").asText() + "/retry")
            .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));

        MvcResult paymentResult = mvc.perform(post("/api/v1/staff/finance/expenses/" + expenseId + "/payments")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"amount\":10.00,\"method\":\"CASH\",\"reference\":\"CASH-EXP-01\",\"note\":\"Part payment\"}"))
            .andExpect(status().isCreated()).andReturn();
        JsonNode paymentResponse = mapper.readTree(paymentResult.getResponse().getContentAsString());
        org.junit.jupiter.api.Assertions.assertEquals("PARTIALLY_PAID", paymentResponse.path("status").asText());

        JsonNode paymentPosting = findPosting(postings(), "EXPENSE_PAYMENT");
        org.junit.jupiter.api.Assertions.assertEquals("POSTED", paymentPosting.path("status").asText());
        org.junit.jupiter.api.Assertions.assertNotNull(paymentPosting.path("journalEntryId").asText());

        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/" + paymentPosting.path("id").asText() + "/retry")
            .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
    }

    @Test void taxBearingExpenseBillAndItsPaymentRemainBlocked() throws Exception {
        String expenseId = createExpense("2.00", "27.00");
        JsonNode billPosting = findPosting(postings(), "EXPENSE_BILL");
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED", billPosting.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(billPosting.path("detail").asText().contains("tax"));

        mvc.perform(post("/api/v1/staff/finance/expenses/" + expenseId + "/payments")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"amount\":5.00,\"method\":\"BANK_TRANSFER\"}"))
            .andExpect(status().isCreated());

        JsonNode paymentPosting = findPosting(postings(), "EXPENSE_PAYMENT");
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED", paymentPosting.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(paymentPosting.path("detail").asText().contains("does not have a posted accounting journal"));
    }

    @Test void recoverableExpenseTaxPostsToSeparateInputTaxAsset() throws Exception {
        String expenseId = createExpense("2.00", "27.00", "RECOVERABLE");
        JsonNode blocked = findPosting(postings(), "EXPENSE_BILL");
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED", blocked.path("status").asText());

        String expenseAccount = account("6002", "Rent expense", "EXPENSE");
        String payableAccount = account("2102", "Taxed expense payable", "LIABILITY");
        String inputTaxAccount = account("1180", "Recoverable input tax", "ASSET");
        mapping("OPERATING_EXPENSES", expenseAccount);
        mapping("EXPENSE_PAYABLE", payableAccount);
        mapping("INPUT_TAX_RECOVERABLE", inputTaxAccount);

        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/" + blocked.path("id").asText() + "/retry")
            .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));

        JsonNode posted = findPosting(postings(), "EXPENSE_BILL");
        String journalId = posted.path("journalEntryId").asText();
        JsonNode lines = journal(journalId).path("lines");
        org.junit.jupiter.api.Assertions.assertEquals(3, lines.size());
        org.junit.jupiter.api.Assertions.assertEquals("6002", lines.get(0).path("accountCode").asText());
        org.junit.jupiter.api.Assertions.assertEquals(25.00, lines.get(0).path("debit").asDouble());
        org.junit.jupiter.api.Assertions.assertEquals("1180", lines.get(1).path("accountCode").asText());
        org.junit.jupiter.api.Assertions.assertEquals(2.00, lines.get(1).path("debit").asDouble());
        org.junit.jupiter.api.Assertions.assertEquals("2102", lines.get(2).path("accountCode").asText());
        org.junit.jupiter.api.Assertions.assertEquals(27.00, lines.get(2).path("credit").asDouble());
    }

    @Test void nonRecoverableExpenseTaxIsIncludedInExpenseCost() throws Exception {
        String expenseId = createExpense("2.00", "27.00", "NON_RECOVERABLE");
        JsonNode blocked = findPosting(postings(), "EXPENSE_BILL");
        String expenseAccount = account("6003", "Rent expense incl tax", "EXPENSE");
        String payableAccount = account("2103", "Nonrecoverable tax payable", "LIABILITY");
        mapping("OPERATING_EXPENSES", expenseAccount);
        mapping("EXPENSE_PAYABLE", payableAccount);

        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/" + blocked.path("id").asText() + "/retry")
            .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        JsonNode posted = findPosting(postings(), "EXPENSE_BILL");
        String journalId = posted.path("journalEntryId").asText();
        JsonNode lines = journal(journalId).path("lines");
        org.junit.jupiter.api.Assertions.assertEquals(2, lines.size());
        org.junit.jupiter.api.Assertions.assertEquals("6003", lines.get(0).path("accountCode").asText());
        org.junit.jupiter.api.Assertions.assertEquals(27.00, lines.get(0).path("debit").asDouble());
        org.junit.jupiter.api.Assertions.assertEquals("2103", lines.get(1).path("accountCode").asText());
        org.junit.jupiter.api.Assertions.assertEquals(27.00, lines.get(1).path("credit").asDouble());
    }

}
