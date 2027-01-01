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
class SupplierCreditNoteIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("credit-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    private String manager() { return "credit-manager"; }

    private String postId(String url, String body) throws Exception {
        MvcResult result = mvc.perform(post(url).with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createRecordedInvoice(String suffix) throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Credit Supplier " + suffix, "Accounts",
            suffix + "@example.test", "+49 30 555 0311", null, null, null));
        String orderId = postId("/api/v1/staff/purchasing/orders",
            "{\"supplierId\":\"" + supplier.getId() + "\",\"orderDate\":\"2026-12-30\","
                + "\"currency\":\"EUR\",\"lines\":[{\"description\":\"Coffee beans\",\"quantity\":10,"
                + "\"unit\":\"KG\",\"unitPrice\":2.50}]}");
        JsonNode order = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String orderLineId = order.get("lines").get(0).get("id").asText();
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/submit")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
        String receipt = "{\"requestKey\":\"credit-receipt-" + suffix + "\",\"receivedAt\":\""
            + Instant.now().minusSeconds(10) + "\",\"lines\":[{\"purchaseOrderLineId\":\""
            + orderLineId + "\",\"quantity\":5}]}";
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(receipt))
            .andExpect(status().isCreated());
        String invoiceId = postId("/api/v1/staff/purchasing/invoices",
            "{\"purchaseOrderId\":\"" + orderId + "\",\"invoiceNumber\":\"INV-CREDIT-" + suffix
                + "\",\"invoiceDate\":\"2026-12-31\",\"taxAmount\":2.38,\"taxTreatment\":\"RECOVERABLE\",\"lines\":[{\"purchaseOrderLineId\":\""
                + orderLineId + "\",\"quantity\":5,\"unitPrice\":2.50}]}");
        MvcResult recorded = mvc.perform(post("/api/v1/staff/purchasing/invoices/" + invoiceId + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andReturn();
        String invoiceLineId = mapper.readTree(recorded.getResponse().getContentAsString())
            .get("lines").get(0).get("id").asText();
        return invoiceId + "|" + invoiceLineId;
    }

    private String createCreditNote(String invoiceId, String invoiceLineId, String number,
            String quantity, String amount, String tax) throws Exception {
        return postId("/api/v1/staff/purchasing/credit-notes",
            "{\"supplierInvoiceId\":\"" + invoiceId + "\",\"creditNoteNumber\":\"" + number
                + "\",\"creditDate\":\"2026-12-31\",\"taxCreditAmount\":" + tax
                + ",\"notes\":\"Supplier credit\",\"lines\":[{\"supplierInvoiceLineId\":\""
                + invoiceLineId + "\",\"creditedQuantity\":" + quantity + ",\"creditAmount\":" + amount + "}]}");
    }

    @Test
    void partialCreditReducesInvoiceNetPayableWithoutChangingTheOriginalInvoice() throws Exception {
        String[] ids = createRecordedInvoice("partial").split("\\|");
        String invoiceId = ids[0], invoiceLineId = ids[1];
        String creditId = createCreditNote(invoiceId, invoiceLineId, "CN-PART-001", "2", "5.00", "0.95");

        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/" + creditId + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RECORDED"))
            .andExpect(jsonPath("$.totalCreditAmount").value(5.95))
            .andExpect(jsonPath("$.lines[0].creditedQuantity").value(2.0))
            .andExpect(jsonPath("$.lines[0].creditAmount").value(5.0));

        mvc.perform(get("/api/v1/staff/purchasing/invoices/" + invoiceId)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalAmount").value(14.88))
            .andExpect(jsonPath("$.creditedAmount").value(5.95))
            .andExpect(jsonPath("$.netPayableAmount").value(8.93))
            .andExpect(jsonPath("$.lines[0].creditedQuantity").value(2.0))
            .andExpect(jsonPath("$.lines[0].creditedAmount").value(5.0))
            .andExpect(jsonPath("$.lines[0].remainingCreditableQuantity").value(3.0))
            .andExpect(jsonPath("$.lines[0].remainingCreditableAmount").value(7.5));
    }

    @Test
    void multipleCreditNotesCannotCreditMoreThanTheOriginalInvoicedQuantityOrAmount() throws Exception {
        String[] ids = createRecordedInvoice("limit").split("\\|");
        String invoiceId = ids[0], invoiceLineId = ids[1];
        String first = createCreditNote(invoiceId, invoiceLineId, "CN-LIMIT-001", "4", "10.00", "1.90");
        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/" + first + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());

        String second = createCreditNote(invoiceId, invoiceLineId, "CN-LIMIT-002", "2", "5.00", "0.48");
        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/" + second + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isConflict());

        String amountOver = createCreditNote(invoiceId, invoiceLineId, "CN-LIMIT-003", "0", "3.00", "0");
        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/" + amountOver + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isConflict());
    }

    @Test
    void amountOnlyPriceAdjustmentIsSupportedAndDuplicateCreditNumbersAreRejected() throws Exception {
        String[] ids = createRecordedInvoice("amount").split("\\|");
        String invoiceId = ids[0], invoiceLineId = ids[1];
        String credit = createCreditNote(invoiceId, invoiceLineId, "CN-AMOUNT-001", "0", "2.00", "0");
        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/" + credit + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalCreditAmount").value(2.0))
            .andExpect(jsonPath("$.lines[0].creditedQuantity").value(0.0));

        mvc.perform(post("/api/v1/staff/purchasing/credit-notes")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"supplierInvoiceId\":\"" + invoiceId + "\",\"creditNoteNumber\":\"cn-amount-001\","
                    + "\"creditDate\":\"2026-12-31\",\"taxCreditAmount\":0,\"lines\":[{\"supplierInvoiceLineId\":\""
                    + invoiceLineId + "\",\"creditedQuantity\":0,\"creditAmount\":1}]}"))
            .andExpect(status().isConflict());
    }

    @Test
    void recordedCreditNotesCannotBeEditedOrVoided() throws Exception {
        String[] ids = createRecordedInvoice("immutable").split("\\|");
        String invoiceId = ids[0], invoiceLineId = ids[1];
        String credit = createCreditNote(invoiceId, invoiceLineId, "CN-IMMUTABLE-001", "1", "2.50", "0.48");
        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/" + credit + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());

        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/" + credit + "/void")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Incorrect credit note\"}"))
            .andExpect(status().isConflict());
    }
}
