package com.aicafe.purchasing;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.finance.Supplier;
import com.aicafe.finance.SupplierRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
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
class SupplierHistoryIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("history-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    private String manager() { return "history-manager"; }

    private String postId(String url, String body) throws Exception {
        MvcResult result = mvc.perform(post(url).with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createOrder(Supplier supplier, String suffix, String orderDate,
            String expectedDate, String quantity, String unitPrice) throws Exception {
        String expected = expectedDate == null ? "" : ",\"expectedDeliveryDate\":\"" + expectedDate + "\"";
        String orderId = postId("/api/v1/staff/purchasing/orders",
            "{\"supplierId\":\"" + supplier.getId() + "\",\"orderDate\":\"" + orderDate + "\""
                + expected + ",\"currency\":\"EUR\",\"lines\":[{\"description\":\"Coffee beans "
                + suffix + "\",\"quantity\":" + quantity + ",\"unit\":\"KG\",\"unitPrice\":" + unitPrice + "}]}");
        JsonNode order = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String lineId = order.get("lines").get(0).get("id").asText();
        return orderId + "|" + lineId;
    }

    private void submit(String orderId) throws Exception {
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/submit")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
    }

    private void receive(String orderId, String lineId, String quantity, String date, String reference) throws Exception {
        String body = "{\"requestKey\":\"history-receipt-" + reference + "\",\"receivedAt\":\""
            + date + "T10:00:00Z\",\"reference\":\"" + reference
            + "\",\"lines\":[{\"purchaseOrderLineId\":\"" + lineId + "\",\"quantity\":" + quantity + "}]}";
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated());
    }

    private String createInvoice(String orderId, String lineId, String number,
            String quantity, String unitPrice) throws Exception {
        return postId("/api/v1/staff/purchasing/invoices",
            "{\"purchaseOrderId\":\"" + orderId + "\",\"invoiceNumber\":\"" + number
                + "\",\"invoiceDate\":\"2026-10-10\",\"dueDate\":\"2026-11-10\",\"taxAmount\":2.38,\"taxTreatment\":\"RECOVERABLE\","
                + "\"lines\":[{\"purchaseOrderLineId\":\"" + lineId + "\",\"quantity\":"
                + quantity + ",\"unitPrice\":" + unitPrice + "}]}");
    }

    private void recordInvoice(String invoiceId) throws Exception {
        mvc.perform(post("/api/v1/staff/purchasing/invoices/" + invoiceId + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
    }

    @Test
    void supplierPerformanceSummarizesDeliveryReliabilityInvoiceMatchingAndCurrencySpend() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("History Supplier", "Accounts",
            "history@example.test", "+49 30 555 0511", null, null, null));

        String[] first = createOrder(supplier, "on-time", "2026-10-01", "2026-10-10", "5", "2.50").split("\\|");
        submit(first[0]);
        receive(first[0], first[1], "5", "2026-10-08", "DELIVERY-ONTIME-1");
        String matchedInvoice = createInvoice(first[0], first[1], "INV-HIST-001", "5", "2.50");
        recordInvoice(matchedInvoice);

        String[] second = createOrder(supplier, "partial", "2026-10-05", "2026-10-10", "5", "2.50").split("\\|");
        submit(second[0]);
        receive(second[0], second[1], "2", "2026-10-12", "DELIVERY-PARTIAL-1");
        String discrepancyInvoice = createInvoice(second[0], second[1], "INV-HIST-002", "1", "3.00");
        recordInvoice(discrepancyInvoice);

        String[] cancelled = createOrder(supplier, "cancelled", "2026-10-06", "2026-10-20", "3", "2.50").split("\\|");
        submit(cancelled[0]);
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + cancelled[0] + "/cancel")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Supplier could not fulfil\"}"))
            .andExpect(status().isOk());

        mvc.perform(get("/api/v1/staff/purchasing/suppliers/" + supplier.getId()
                + "/performance?from=2026-10-01&to=2026-10-31")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.submittedOrders").value(3))
            .andExpect(jsonPath("$.cancelledOrders").value(1))
            .andExpect(jsonPath("$.fullyReceivedOrders").value(1))
            .andExpect(jsonPath("$.partiallyReceivedOrders").value(1))
            .andExpect(jsonPath("$.notReceivedOrders").value(0))
            .andExpect(jsonPath("$.deliveriesWithExpectedDate").value(1))
            .andExpect(jsonPath("$.onTimeDeliveries").value(1))
            .andExpect(jsonPath("$.onTimeRatePercent").value(100.0))
            .andExpect(jsonPath("$.averageLeadTimeDays").value(7.0))
            .andExpect(jsonPath("$.recordedInvoices").value(2))
            .andExpect(jsonPath("$.matchedInvoices").value(1))
            .andExpect(jsonPath("$.discrepancyInvoices").value(1))
            .andExpect(jsonPath("$.spendByCurrency[0].currency").value("EUR"));
    }

    @Test
    void purchaseHistoryCanBeFilteredBySupplierDateAndInvoiceNumberAndIncludesReceipts() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("History Search Supplier", "Accounts",
            "history-search@example.test", "+49 30 555 0512", null, null, null));
        String[] order = createOrder(supplier, "search", "2026-10-01", "2026-10-10", "5", "2.50").split("\\|");
        submit(order[0]);
        receive(order[0], order[1], "5", "2026-10-08", "DELIVERY-SEARCH-1");
        String invoice = createInvoice(order[0], order[1], "INV-SEARCH-777", "5", "2.50");
        recordInvoice(invoice);
        JsonNode invoiceData = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/invoices/" + invoice)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String invoiceLineId = invoiceData.get("lines").get(0).get("id").asText();
        String credit = postId("/api/v1/staff/purchasing/credit-notes",
            "{\"supplierInvoiceId\":\"" + invoice + "\",\"creditNoteNumber\":\"CN-SEARCH-001\","
                + "\"creditDate\":\"2026-10-16\",\"taxCreditAmount\":0.48,\"lines\":[{\"supplierInvoiceLineId\":\""
                + invoiceLineId + "\",\"creditedQuantity\":1,\"creditAmount\":2.50}]}");
        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/" + credit + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
        mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestKey\":\"history-payment-search\",\"paymentDate\":\"2026-10-17\","
                    + "\"method\":\"BANK_TRANSFER\",\"allocations\":[{\"supplierInvoiceId\":\""
                    + invoice + "\",\"amount\":5.00}]}"))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/purchasing/history")
                .param("supplierId", supplier.getId().toString())
                .param("from", "2026-10-01").param("to", "2026-10-31")
                .param("search", "INV-SEARCH-777")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].supplierName").value("History Search Supplier"))
            .andExpect(jsonPath("$[0].invoices[0].invoiceNumber").value("INV-SEARCH-777"))
            .andExpect(jsonPath("$[0].receipts.length()").value(1))
            .andExpect(jsonPath("$[0].receipts[0].reference").value("DELIVERY-SEARCH-1"))
            .andExpect(jsonPath("$[0].invoices[0].credits[0].creditNoteNumber").value("CN-SEARCH-001"))
            .andExpect(jsonPath("$[0].invoices[0].payments[0].amount").value(5.00))
            .andExpect(jsonPath("$[0].lines[0].receivedQuantity").value(5.0))
            .andExpect(jsonPath("$[0].receivingStatus").value("RECEIVED"));
    }

    @Test
    void invalidHistoryDateRangeIsRejected() throws Exception {
        mvc.perform(get("/api/v1/staff/purchasing/history")
                .param("from", "2026-11-01").param("to", "2026-10-01")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isBadRequest());
    }
}
