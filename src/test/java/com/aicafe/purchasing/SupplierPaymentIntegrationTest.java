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
class SupplierPaymentIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("payment-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    private String manager() { return "payment-manager"; }

    private String postId(String url, String body) throws Exception {
        MvcResult result = mvc.perform(post(url).with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private Supplier supplier(String suffix) {
        return suppliers.saveAndFlush(new Supplier("Payment Supplier " + suffix, "Accounts",
            suffix + "@example.test", "+49 30 555 0411", null, null, null));
    }

    private String createRecordedInvoice(Supplier supplier, String suffix, String currency, String dueDate) throws Exception {
        String orderId = postId("/api/v1/staff/purchasing/orders",
            "{\"supplierId\":\"" + supplier.getId() + "\",\"orderDate\":\"2026-10-01\","
                + "\"currency\":\"" + currency + "\",\"lines\":[{\"description\":\"Coffee beans\","
                + "\"quantity\":10,\"unit\":\"KG\",\"unitPrice\":2.50}]}");
        JsonNode order = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String orderLineId = order.get("lines").get(0).get("id").asText();
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/submit")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
        String receipt = "{\"requestKey\":\"payment-receipt-" + suffix + "\",\"receivedAt\":\""
            + Instant.parse("2026-10-02T10:00:00Z") + "\",\"lines\":[{\"purchaseOrderLineId\":\""
            + orderLineId + "\",\"quantity\":5}]}";
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(receipt))
            .andExpect(status().isCreated());
        String due = dueDate == null ? "" : ",\"dueDate\":\"" + dueDate + "\"";
        String invoiceId = postId("/api/v1/staff/purchasing/invoices",
            "{\"purchaseOrderId\":\"" + orderId + "\",\"invoiceNumber\":\"INV-PAY-" + suffix
                + "\",\"invoiceDate\":\"2026-10-03\"" + due + ",\"taxAmount\":2.38,\"taxTreatment\":\"RECOVERABLE\","
                + "\"lines\":[{\"purchaseOrderLineId\":\"" + orderLineId + "\",\"quantity\":5,\"unitPrice\":2.50}]}");
        mvc.perform(post("/api/v1/staff/purchasing/invoices/" + invoiceId + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
        return invoiceId;
    }

    private String payment(String allocations, String method, String key) {
        return "{\"requestKey\":\"" + key + "\",\"paymentDate\":\"2026-12-31\",\"method\":\"" + method
            + "\",\"reference\":\"BANK-REF-100\",\"notes\":\"Supplier settlement\",\"allocations\":["
            + allocations + "]}";
    }

    @Test
    void partialAndFinalPaymentsUpdateInvoiceOutstandingBalance() throws Exception {
        Supplier supplier = supplier("partial");
        String invoice = createRecordedInvoice(supplier, "partial", "EUR", "2026-12-15");

        mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(payment("{\"supplierInvoiceId\":\"" + invoice + "\",\"amount\":5.00}", "BANK_TRANSFER", "pay-partial-1")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.amount").value(5.00))
            .andExpect(jsonPath("$.allocations[0].amount").value(5.00));

        mvc.perform(get("/api/v1/staff/purchasing/invoices/" + invoice)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.paidAmount").value(5.00))
            .andExpect(jsonPath("$.outstandingAmount").value(9.88));

        mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(payment("{\"supplierInvoiceId\":\"" + invoice + "\",\"amount\":9.88}", "BANK_TRANSFER", "pay-partial-2")))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/purchasing/invoices/" + invoice)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.paidAmount").value(14.88))
            .andExpect(jsonPath("$.outstandingAmount").value(0.00));
    }

    @Test
    void retryWithTheSameRequestKeyDoesNotRecordOrAllocatePaymentTwice() throws Exception {
        Supplier supplier = supplier("retry");
        String invoice = createRecordedInvoice(supplier, "retry", "EUR", "2026-12-15");
        String body = payment("{\"supplierInvoiceId\":\"" + invoice + "\",\"amount\":5.00}", "BANK_TRANSFER", "pay-retry-stable");
        MvcResult first = mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        MvcResult retry = mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        String firstId = mapper.readTree(first.getResponse().getContentAsString()).get("id").asText();
        String retryId = mapper.readTree(retry.getResponse().getContentAsString()).get("id").asText();
        org.junit.jupiter.api.Assertions.assertEquals(firstId, retryId);

        mvc.perform(get("/api/v1/staff/purchasing/payments").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/v1/staff/purchasing/invoices/" + invoice).with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.paidAmount").value(5.00));

        String changed = payment("{\"supplierInvoiceId\":\"" + invoice + "\",\"amount\":6.00}", "BANK_TRANSFER", "pay-retry-stable");
        mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(changed))
            .andExpect(status().isConflict());
    }

    @Test
    void oneSupplierPaymentCanBeAllocatedAcrossMultipleInvoices() throws Exception {
        Supplier supplier = supplier("multi");
        String first = createRecordedInvoice(supplier, "multi-a", "EUR", "2026-12-15");
        String second = createRecordedInvoice(supplier, "multi-b", "EUR", "2026-12-20");

        mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(payment("{\"supplierInvoiceId\":\"" + first + "\",\"amount\":4.00},"
                    + "{\"supplierInvoiceId\":\"" + second + "\",\"amount\":6.00}", "BANK_TRANSFER", "pay-multi-1")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.amount").value(10.00))
            .andExpect(jsonPath("$.allocations.length()").value(2));
    }

    @Test
    void paymentCannotExceedOutstandingOrMixSuppliersAndCurrencies() throws Exception {
        Supplier supplier = supplier("limits");
        String invoice = createRecordedInvoice(supplier, "limits-eur", "EUR", "2026-12-15");
        mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(payment("{\"supplierInvoiceId\":\"" + invoice + "\",\"amount\":14.89}", "BANK_TRANSFER", "pay-limit-1")))
            .andExpect(status().isConflict());

        String usdInvoice = createRecordedInvoice(supplier, "limits-usd", "USD", "2026-12-15");
        mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(payment("{\"supplierInvoiceId\":\"" + invoice + "\",\"amount\":1.00},"
                    + "{\"supplierInvoiceId\":\"" + usdInvoice + "\",\"amount\":1.00}", "BANK_TRANSFER", "pay-limit-2")))
            .andExpect(status().isBadRequest());
    }

    @Test
    void recordedCreditsReducePaymentCapacityAndCanCreateSupplierCreditAfterSettlement() throws Exception {
        Supplier supplier = supplier("credit-balance");
        String invoice = createRecordedInvoice(supplier, "credit-balance", "EUR", "2026-12-15");
        JsonNode invoiceData = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/invoices/" + invoice)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String invoiceLineId = invoiceData.get("lines").get(0).get("id").asText();

        mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(payment("{\"supplierInvoiceId\":\"" + invoice + "\",\"amount\":14.88}", "BANK_TRANSFER", "pay-credit-full")))
            .andExpect(status().isCreated());

        String creditId = postId("/api/v1/staff/purchasing/credit-notes",
            "{\"supplierInvoiceId\":\"" + invoice + "\",\"creditNoteNumber\":\"CN-PAY-001\","
                + "\"creditDate\":\"2026-12-31\",\"taxCreditAmount\":0.95,\"lines\":[{\"supplierInvoiceLineId\":\""
                + invoiceLineId + "\",\"creditedQuantity\":2,\"creditAmount\":5.00}]}");
        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/" + creditId + "/record")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());

        mvc.perform(get("/api/v1/staff/purchasing/invoices/" + invoice)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.netPayableAmount").value(8.93))
            .andExpect(jsonPath("$.paidAmount").value(14.88))
            .andExpect(jsonPath("$.outstandingAmount").value(-5.95));

        mvc.perform(get("/api/v1/staff/purchasing/payables?asOf=2026-12-31")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies[0].supplierCredit").value(5.95))
            .andExpect(jsonPath("$.currencies[0].totalPayable").value(0.00));
    }

    @Test
    void accountsPayableAgingSeparatesDueDatesAndCurrenciesWithoutFx() throws Exception {
        Supplier supplier = supplier("aging");
        String overdue = createRecordedInvoice(supplier, "aging-overdue", "EUR", "2026-11-30");
        String current = createRecordedInvoice(supplier, "aging-current", "EUR", "2027-01-15");
        createRecordedInvoice(supplier, "aging-no-date", "EUR", null);
        mvc.perform(post("/api/v1/staff/purchasing/payments")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(payment("{\"supplierInvoiceId\":\"" + overdue + "\",\"amount\":4.00}", "BANK_TRANSFER", "pay-aging-1")))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/purchasing/payables?asOf=2026-12-31")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.asOfDate").value("2026-12-31"))
            .andExpect(jsonPath("$.currencies.length()").value(1))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].days31To60").value(10.88))
            .andExpect(jsonPath("$.currencies[0].current").value(14.88))
            .andExpect(jsonPath("$.currencies[0].noDueDate").value(14.88))
            .andExpect(jsonPath("$.currencies[0].totalPayable").value(40.64))
            .andExpect(jsonPath("$.currencies[0].invoices.length()").value(3));
    }
}
