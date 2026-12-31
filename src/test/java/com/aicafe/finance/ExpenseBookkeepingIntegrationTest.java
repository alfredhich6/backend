package com.aicafe.finance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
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
class ExpenseBookkeepingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("finance-owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("finance-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void supplierAndExpenseEndpointsAreManagerOnly() throws Exception {
        mvc.perform(get("/api/v1/staff/finance/suppliers")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/staff/finance/suppliers").with(user("finance-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff/finance/expenses").with(user("finance-owner").roles("MANAGER")))
            .andExpect(status().isOk());
    }

    @Test
    void recordsSupplierBillAndAppendOnlyPartialPayments() throws Exception {
        MvcResult supplierResult = mvc.perform(post("/api/v1/staff/finance/suppliers")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Northside Coffee Roasters","contactName":"Accounts Team","email":"accounts@example.test","phone":"+49 30 555 0100"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.name").value("Northside Coffee Roasters"))
            .andReturn();
        JsonNode supplier = mapper.readTree(supplierResult.getResponse().getContentAsString());

        MvcResult billResult = mvc.perform(post("/api/v1/staff/finance/expenses")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"supplierId":"%s","invoiceNumber":"INV-2026-041","description":"Coffee beans delivery","category":"INGREDIENTS","incurredDate":"2026-12-01","dueDate":"2026-12-31","currency":"EUR","netAmount":100.00,"taxAmount":7.00,"grossAmount":107.00,"recurring":false}
                    """.formatted(supplier.get("id").asText())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andExpect(jsonPath("$.paidAmount").value(0.00))
            .andExpect(jsonPath("$.outstandingAmount").value(107.00))
            .andReturn();
        JsonNode bill = mapper.readTree(billResult.getResponse().getContentAsString());
        String id = bill.get("id").asText();

        mvc.perform(post("/api/v1/staff/finance/expenses/" + id + "/payments")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amount":40.00,"method":"BANK_TRANSFER","reference":"BANK-001","note":"First instalment"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PARTIALLY_PAID"))
            .andExpect(jsonPath("$.paidAmount").value(40.00))
            .andExpect(jsonPath("$.outstandingAmount").value(67.00))
            .andExpect(jsonPath("$.payments.length()").value(1));

        mvc.perform(post("/api/v1/staff/finance/expenses/" + id + "/payments")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amount":68.00,"method":"BANK_TRANSFER"}
                    """))
            .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/staff/finance/expenses/" + id + "/payments")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amount":67.00,"method":"BANK_TRANSFER","reference":"BANK-002"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PAID"))
            .andExpect(jsonPath("$.paidAmount").value(107.00))
            .andExpect(jsonPath("$.outstandingAmount").value(0.00))
            .andExpect(jsonPath("$.payments.length()").value(2));

        mvc.perform(get("/api/v1/staff/finance/expenses").with(user("finance-owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].invoiceNumber").value("INV-2026-041"))
            .andExpect(jsonPath("$[0].currency").value("EUR"))
            .andExpect(jsonPath("$[0].payments.length()").value(2));
    }

    @Test
    void rejectsInvalidBillTotalsAndDueDates() throws Exception {
        mvc.perform(post("/api/v1/staff/finance/expenses")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"Electricity","category":"UTILITIES","incurredDate":"2026-12-10","dueDate":"2026-12-01","currency":"EUR","netAmount":100.00,"taxAmount":19.00,"grossAmount":120.00,"recurring":true}
                    """))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/staff/finance/expenses")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"Electricity","category":"UTILITIES","incurredDate":"2026-12-01","currency":"EUR","netAmount":100.00,"taxAmount":19.00,"grossAmount":120.00,"recurring":true}
                    """))
            .andExpect(status().isBadRequest());
    }

    @Test
    void expenseReportSeparatesCurrenciesCategoriesPaymentsAndAsOfAging() throws Exception {
        LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
        MvcResult oldBillResult = mvc.perform(post("/api/v1/staff/finance/expenses")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"Old utility bill","category":"UTILITIES","incurredDate":"%s","dueDate":"%s","currency":"EUR","netAmount":100.00,"taxAmount":0.00,"grossAmount":100.00,"recurring":false}
                    """.formatted(today.minusDays(50), today.minusDays(40))))
            .andExpect(status().isCreated()).andReturn();
        JsonNode oldBill = mapper.readTree(oldBillResult.getResponse().getContentAsString());
        mvc.perform(post("/api/v1/staff/finance/expenses/" + oldBill.get("id").asText() + "/payments")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":40.00,\"method\":\"BANK_TRANSFER\"}"))
            .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/staff/finance/expenses")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"Current utility bill","category":"UTILITIES","incurredDate":"%s","dueDate":"%s","currency":"EUR","netAmount":100.00,"taxAmount":19.00,"grossAmount":119.00,"recurring":false}
                    """.formatted(today.minusDays(1), today.plusDays(10))))
            .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/staff/finance/expenses")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"USD repair","category":"REPAIRS","incurredDate":"%s","dueDate":"%s","currency":"USD","netAmount":50.00,"taxAmount":0.00,"grossAmount":50.00,"recurring":false}
                    """.formatted(today, today.plusDays(2))))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/finance/expenses/report")
                .param("fromDate", today.minusDays(2).toString())
                .param("toDate", today.toString()).param("timeZone", "UTC")
                .with(user("finance-owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies.length()").value(2))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].billCount").value(1))
            .andExpect(jsonPath("$.currencies[0].grossExpense").value(119.00))
            .andExpect(jsonPath("$.currencies[0].paymentsRecordedInPeriod").value(40.00))
            .andExpect(jsonPath("$.currencies[0].outstandingBalance").value(179.00))
            .andExpect(jsonPath("$.currencies[0].current").value(119.00))
            .andExpect(jsonPath("$.currencies[0].days31To60").value(60.00))
            .andExpect(jsonPath("$.currencies[1].currency").value("USD"))
            .andExpect(jsonPath("$.currencies[1].grossExpense").value(50.00))
            .andExpect(jsonPath("$.categories.length()").value(2))
            .andExpect(jsonPath("$.reportingNotes").value(org.hamcrest.Matchers.containsString("not ingredient COGS")));
    }

    @Test
    void expenseReportIsManagerOnlyAndValidatesDateRangeAndTimeZone() throws Exception {
        LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
        mvc.perform(get("/api/v1/staff/finance/expenses/report")
                .param("fromDate", today.toString()).param("toDate", today.toString()).param("timeZone", "UTC"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/staff/finance/expenses/report")
                .param("fromDate", today.toString()).param("toDate", today.toString()).param("timeZone", "UTC")
                .with(user("finance-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff/finance/expenses/report")
                .param("fromDate", today.minusDays(400).toString()).param("toDate", today.toString()).param("timeZone", "UTC")
                .with(user("finance-owner").roles("MANAGER")))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/staff/finance/expenses/report")
                .param("fromDate", today.toString()).param("toDate", today.toString()).param("timeZone", "Not/AZone")
                .with(user("finance-owner").roles("MANAGER")))
            .andExpect(status().isBadRequest());
    }

}
