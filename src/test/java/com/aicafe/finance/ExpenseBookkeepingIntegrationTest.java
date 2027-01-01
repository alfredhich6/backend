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
    void expenseReportSeparatesIncurredBillsAndPaymentsByCurrency() throws Exception {
        LocalDate reportEnd = LocalDate.now(ZoneOffset.UTC);
        LocalDate reportStart = reportEnd.minusMonths(1).withDayOfMonth(1);
        MvcResult eurBillResult = mvc.perform(post("/api/v1/staff/finance/expenses")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"Coffee beans","category":"INGREDIENTS","incurredDate":"%s","dueDate":"%s","currency":"EUR","netAmount":100.00,"taxAmount":7.00,"grossAmount":107.00,"recurring":false}
                    """.formatted(reportStart, reportEnd.plusDays(5))))
            .andExpect(status().isCreated())
            .andReturn();
        String eurBillId = mapper.readTree(eurBillResult.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(post("/api/v1/staff/finance/expenses/" + eurBillId + "/payments")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":40.00,\"method\":\"BANK_TRANSFER\"}"))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/staff/finance/expenses/" + eurBillId + "/payments")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":67.00,\"method\":\"BANK_TRANSFER\"}"))
            .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/staff/finance/expenses")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"Electricity","category":"UTILITIES","incurredDate":"%s","dueDate":"%s","currency":"GBP","netAmount":50.00,"taxAmount":10.00,"grossAmount":60.00,"recurring":true}
                    """.formatted(reportStart.plusDays(14), reportEnd.minusDays(1))))
            .andExpect(status().isCreated());

        MvcResult oldBillResult = mvc.perform(post("/api/v1/staff/finance/expenses")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"Old insurance bill","category":"INSURANCE","incurredDate":"%s","dueDate":"%s","currency":"JPY","netAmount":45.00,"taxAmount":5.00,"grossAmount":50.00,"recurring":false}
                    """.formatted(reportStart.minusDays(16), reportStart.minusDays(1))))
            .andExpect(status().isCreated())
            .andReturn();
        String oldBillId = mapper.readTree(oldBillResult.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(post("/api/v1/staff/finance/expenses/" + oldBillId + "/payments")
                .with(user("finance-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":50.00,\"method\":\"CASH\"}"))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/finance/expense-report")
                .param("fromDate", reportStart.toString()).param("toDate", reportEnd.toString()).param("timeZone", "UTC")
                .with(user("finance-owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.billCount").value(2))
            .andExpect(jsonPath("$.paymentCount").value(3))
            .andExpect(jsonPath("$.currencies.length()").value(3))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].grossAmount").value(107.00))
            .andExpect(jsonPath("$.currencies[0].paidAgainstPeriodBillsToDate").value(107.00))
            .andExpect(jsonPath("$.currencies[0].outstandingNow").value(0.00))
            .andExpect(jsonPath("$.currencies[0].paymentsRecordedInPeriod").value(107.00))
            .andExpect(jsonPath("$.currencies[1].currency").value("GBP"))
            .andExpect(jsonPath("$.currencies[1].grossAmount").value(60.00))
            .andExpect(jsonPath("$.currencies[1].outstandingNow").value(60.00))
            .andExpect(jsonPath("$.currencies[1].overdueBillCount").value(1))
            .andExpect(jsonPath("$.currencies[2].currency").value("JPY"))
            .andExpect(jsonPath("$.currencies[2].billCount").value(0))
            .andExpect(jsonPath("$.currencies[2].paymentsRecordedInPeriod").value(50.00))
            .andExpect(jsonPath("$.categories.length()").value(2))
            .andExpect(jsonPath("$.paymentsByMethod[0].currency").value("EUR"))
            .andExpect(jsonPath("$.paymentsByMethod[0].method").value("BANK_TRANSFER"))
            .andExpect(jsonPath("$.paymentsByMethod[0].amount").value(107.00))
            .andExpect(jsonPath("$.paymentsByMethod[1].currency").value("JPY"))
            .andExpect(jsonPath("$.paymentsByMethod[1].method").value("CASH"))
            .andExpect(jsonPath("$.paymentsByMethod[1].amount").value(50.00))
            .andExpect(jsonPath("$.reportingNotes").value(org.hamcrest.Matchers.containsString("not subtracted from ingredient contribution")));
    }

    @Test
    void staffCannotReadExpenseReportAndInvalidDateRangesAreRejected() throws Exception {
        mvc.perform(get("/api/v1/staff/finance/expense-report")
                .param("fromDate", "2026-12-01").param("toDate", "2026-12-31").param("timeZone", "UTC")
                .with(user("finance-staff").roles("STAFF")))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/staff/finance/expense-report")
                .param("fromDate", "2025-01-01").param("toDate", "2026-12-31").param("timeZone", "UTC")
                .with(user("finance-owner").roles("MANAGER")))
            .andExpect(status().isBadRequest());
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
}
