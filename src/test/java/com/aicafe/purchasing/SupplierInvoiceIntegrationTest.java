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
class SupplierInvoiceIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("invoice-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    private String manager() { return "invoice-manager"; }

    private String postId(String url, String body) throws Exception {
        MvcResult result = mvc.perform(post(url).with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createOrder(String invoiceNumber) throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Invoice Supplier " + invoiceNumber,
            "Accounts", invoiceNumber.toLowerCase() + "@example.test", "+49 30 555 0211", null, null, null));
        String orderId = postId("/api/v1/staff/purchasing/orders",
            "{\"supplierId\":\"" + supplier.getId() + "\",\"orderDate\":\"2026-12-30\","
                + "\"currency\":\"EUR\",\"lines\":[{\"description\":\"Coffee beans\",\"quantity\":10,"
                + "\"unit\":\"KG\",\"unitPrice\":2.50}]}");
        JsonNode order = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String lineId = order.get("lines").get(0).get("id").asText();
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/submit")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
        return orderId + "|" + lineId;
    }

    private void receive(String orderId, String lineId, String quantity, String key) throws Exception {
        String body = "{\"requestKey\":\"" + key + "\",\"receivedAt\":\"" + Instant.now().minusSeconds(10)
            + "\",\"lines\":[{\"purchaseOrderLineId\":\"" + lineId + "\",\"quantity\":" + quantity + "}]}";
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated());
    }

    private String createInvoice(String orderId, String lineId, String number, String quantity, String unitPrice) throws Exception {
        return postId("/api/v1/staff/purchasing/invoices",
            "{\"purchaseOrderId\":\"" + orderId + "\",\"invoiceNumber\":\"" + number
                + "\",\"invoiceDate\":\"2026-12-31\",\"dueDate\":\"2027-01-30\",\"taxAmount\":2.38,\"taxTreatment\":\"RECOVERABLE\","
                + "\"notes\":\"Supplier invoice\",\"lines\":[{\"purchaseOrderLineId\":\"" + lineId
                + "\",\"quantity\":" + quantity + ",\"unitPrice\":" + unitPrice + "}]}");
    }

    private String recordInvoice(String invoiceId) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/purchasing/invoices/" + invoiceId + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andReturn();
        return result.getResponse().getContentAsString();
    }

    @Test
    void invoiceMatchesReceivedQuantityAndComputesTaxAndTotalFromEnteredAmounts() throws Exception {
        String[] ids = createOrder("matched").split("\\|");
        String orderId = ids[0], lineId = ids[1];
        receive(orderId, lineId, "5", "invoice-receipt-match-01");
        String invoiceId = createInvoice(orderId, lineId, "INV-MATCH-001", "5", "2.50");

        mvc.perform(post("/api/v1/staff/purchasing/invoices/" + invoiceId + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("MATCHED"))
            .andExpect(jsonPath("$.subtotal").value(12.50))
            .andExpect(jsonPath("$.taxAmount").value(2.38))
            .andExpect(jsonPath("$.totalAmount").value(14.88))
            .andExpect(jsonPath("$.lines[0].matchStatus").value("MATCHED"))
            .andExpect(jsonPath("$.lines[0].receivedQuantityAtRecord").value(5.0))
            .andExpect(jsonPath("$.lines[0].cumulativeInvoicedQuantity").value(5.0));
    }

    @Test
    void invoiceForMoreThanReceivedButNotMoreThanOrderedWaitsForDelivery() throws Exception {
        String[] ids = createOrder("pending").split("\\|");
        String orderId = ids[0], lineId = ids[1];
        receive(orderId, lineId, "4", "invoice-receipt-pending-01");
        String invoiceId = createInvoice(orderId, lineId, "INV-PENDING-001", "6", "2.50");

        mvc.perform(post("/api/v1/staff/purchasing/invoices/" + invoiceId + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING_RECEIPT"))
            .andExpect(jsonPath("$.lines[0].matchStatus").value("PENDING_RECEIPT"))
            .andExpect(jsonPath("$.lines[0].matchNote").value(org.hamcrest.Matchers.containsString("received so far")));

        receive(orderId, lineId, "2", "invoice-receipt-pending-02");
        mvc.perform(get("/api/v1/staff/purchasing/invoices/" + invoiceId)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("MATCHED"))
            .andExpect(jsonPath("$.lines[0].matchStatus").value("MATCHED"))
            .andExpect(jsonPath("$.lines[0].currentlyReceivedQuantity").value(6.0))
            .andExpect(jsonPath("$.lines[0].receivedQuantityAtRecord").value(4.0));
    }

    @Test
    void priceMismatchAndCumulativeOverBillingAreRecordedAsDiscrepancies() throws Exception {
        String[] ids = createOrder("overbill").split("\\|");
        String orderId = ids[0], lineId = ids[1];
        receive(orderId, lineId, "10", "invoice-receipt-overbill-01");
        String first = createInvoice(orderId, lineId, "INV-OVER-001", "6", "2.50");
        mvc.perform(post("/api/v1/staff/purchasing/invoices/" + first + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("MATCHED"));

        String second = createInvoice(orderId, lineId, "INV-OVER-002", "5", "2.50");
        mvc.perform(post("/api/v1/staff/purchasing/invoices/" + second + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DISCREPANCY"))
            .andExpect(jsonPath("$.lines[0].matchStatus").value("DISCREPANCY"))
            .andExpect(jsonPath("$.lines[0].matchNote").value(org.hamcrest.Matchers.containsString("exceeds the ordered quantity")));

        String priceMismatch = createInvoice(orderId, lineId, "INV-PRICE-001", "1", "3.00");
        mvc.perform(post("/api/v1/staff/purchasing/invoices/" + priceMismatch + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DISCREPANCY"))
            .andExpect(jsonPath("$.lines[0].matchNote").value(org.hamcrest.Matchers.containsString("differs from the purchase-order unit price")));
    }

    @Test
    void supplierInvoiceNumbersAreUniqueAndRecordedInvoicesCannotBeEditedOrVoided() throws Exception {
        String[] ids = createOrder("duplicate").split("\\|");
        String orderId = ids[0], lineId = ids[1];
        receive(orderId, lineId, "2", "invoice-receipt-duplicate-01");
        String first = createInvoice(orderId, lineId, "INV-DUP-001", "1", "2.50");
        mvc.perform(post("/api/v1/staff/purchasing/invoices/" + first + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
        mvc.perform(put("/api/v1/staff/purchasing/invoices/" + first)
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purchaseOrderId\":\"" + orderId + "\",\"invoiceNumber\":\"INV-DUP-001\","
                    + "\"invoiceDate\":\"2026-12-31\",\"taxAmount\":0,\"lines\":[{\"purchaseOrderLineId\":\""
                    + lineId + "\",\"quantity\":1,\"unitPrice\":2.50}]}"))
            .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/staff/purchasing/invoices/" + first + "/void")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Incorrect invoice\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    void duplicateInvoiceNumberIsRejectedForSameSupplier() throws Exception {
        String[] ids = createOrder("dupnumber").split("\\|");
        String orderId = ids[0], lineId = ids[1];
        createInvoice(orderId, lineId, "SUPPLIER-INV-99", "1", "2.50");
        mvc.perform(post("/api/v1/staff/purchasing/invoices")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purchaseOrderId\":\"" + orderId + "\",\"invoiceNumber\":\"supplier-inv-99\","
                    + "\"invoiceDate\":\"2026-12-31\",\"taxAmount\":0,\"lines\":[{\"purchaseOrderLineId\":\""
                    + lineId + "\",\"quantity\":1,\"unitPrice\":2.50}]}"))
            .andExpect(status().isConflict());
    }
}
