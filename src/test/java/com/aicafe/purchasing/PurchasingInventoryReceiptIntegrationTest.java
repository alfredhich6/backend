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
import java.time.LocalDate;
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
class PurchasingInventoryReceiptIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("po-stock-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    private String manager() { return "po-stock-manager"; }

    private String postAndGetId(String url, String body) throws Exception {
        MvcResult result = mvc.perform(post(url).with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createIngredient(String name, String unit) throws Exception {
        return postAndGetId("/api/v1/staff/inventory/ingredients",
            "{\"name\":\"" + name + "\",\"baseUnit\":\"" + unit + "\"}");
    }

    private String createLocation(String name) throws Exception {
        return postAndGetId("/api/v1/staff/inventory/locations", "{\"name\":\"" + name + "\"}");
    }

    private String createPack(String ingredientId, String supplierId) throws Exception {
        return postAndGetId("/api/v1/staff/inventory/purchase-packs",
            "{\"ingredientId\":\"" + ingredientId + "\",\"supplierId\":\"" + supplierId
                + "\",\"packLabel\":\"1 kg bag\",\"packQuantity\":1,\"packUnit\":\"KG\"}");
    }

    private String createSubmittedOrder(String supplierId, String currency) throws Exception {
        String body = "{\"supplierId\":\"" + supplierId + "\",\"orderDate\":\"2026-12-31\","
            + "\"currency\":\"" + currency + "\",\"lines\":[{\"description\":\"Coffee beans\","
            + "\"quantity\":4,\"unit\":\"KG\",\"unitPrice\":18.50}]}";
        String orderId = postAndGetId("/api/v1/staff/purchasing/orders", body);
        JsonNode order = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId)
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String lineId = order.get("lines").get(0).get("id").asText();
        String packId = testPackId;
        String locationId = testLocationId;
        mvc.perform(put("/api/v1/staff/purchasing/orders/" + orderId + "/lines/" + lineId + "/inventory-mapping")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purchasePackId\":\"" + packId + "\",\"locationId\":\"" + locationId + "\"}"))
            .andExpect(status().isOk());
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/submit")
                .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
        return orderId + "|" + lineId;
    }

    private String testPackId;
    private String testLocationId;

    private String receiveBody(String key, String lineId, String quantity, String fx) {
        return "{\"requestKey\":\"" + key + "\",\"receivedAt\":\"" + Instant.now().minusSeconds(30)
            + "\",\"reference\":\"SUPPLIER-DN-01\",\"lines\":[{\"purchaseOrderLineId\":\""
            + lineId + "\",\"quantity\":" + quantity + ",\"actualUnitPrice\":20.00}]" + fx + "}";
    }

    @Test
    void mappedBaseCurrencyDeliveryPostsPhysicalStockAndMovingWeightedAverageExactlyOnce() throws Exception {
        String ingredientId = createIngredient("Coffee beans", "G");
        testLocationId = createLocation("Main storage");
        Supplier supplier = suppliers.saveAndFlush(new Supplier("PO Roastery", "Accounts", "po@example.test",
            "+49 30 555 0112", null, null, null));
        testPackId = createPack(ingredientId, supplier.getId().toString());
        String[] ids = createSubmittedOrder(supplier.getId().toString(), "EUR").split("\\|");
        String orderId = ids[0], lineId = ids[1];

        String deliveryPayload = receiveBody("po-stock-receipt-0001", lineId, "1.5", "");
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(deliveryPayload))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].lines[0].inventoryPostingStatus").value("POSTED_VALUED"))
            .andExpect(jsonPath("$[0].lines[0].inventoryPostedQuantityBase").value(1500.0))
            .andExpect(jsonPath("$[0].lines[0].inventoryBaseCurrency").value("EUR"))
            .andExpect(jsonPath("$[0].lines[0].inventoryBaseValue").value(30.0));

        mvc.perform(get("/api/v1/staff/inventory/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].onHand").value(1500.0));
        mvc.perform(get("/api/v1/staff/inventory/valuation/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].inventoryValue").value(30.0))
            .andExpect(jsonPath("$[0].averageUnitCost").value(0.02));

        // Replaying the same delivery request must not post the same stock twice.
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(deliveryPayload))
            .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/staff/inventory/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].onHand").value(1500.0));
        mvc.perform(get("/api/v1/staff/inventory/movements").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void delayedFxRetryDoesNotBackdateCostAfterLaterStockMovements() throws Exception {
        String ingredientId = createIngredient("Unvalued imported coffee", "G");
        testLocationId = createLocation("Quarantine store");
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Delayed FX Supplier", "Accounts", "fx@example.test",
            "+49 30 555 0114", null, null, null));
        testPackId = createPack(ingredientId, supplier.getId().toString());
        String[] ids = createSubmittedOrder(supplier.getId().toString(), "USD").split("\\|");
        String orderId = ids[0], lineId = ids[1];
        String deliveryPayload = receiveBody("po-stock-receipt-0003", lineId, "1.5", "");
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(deliveryPayload))
            .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/staff/inventory/manual-receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"" + UUID.randomUUID() + "\",\"ingredientId\":\"" + ingredientId
                    + "\",\"locationId\":\"" + testLocationId + "\",\"quantityBase\":500,\"reason\":\"Later physical delivery\"}"))
            .andExpect(status().isCreated());

        JsonNode history = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")))
            .andReturn().getResponse().getContentAsString());
        String receiptId = history.get(0).get("id").asText();
        String receiptLineId = history.get(0).get("lines").get(0).get("id").asText();
        String retry = "{\"exchangeRateToBase\":0.9,\"exchangeRateDate\":\"" + LocalDate.now()
            + "\",\"exchangeRateSource\":\"Documented supplier invoice FX rate\"}";

        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts/" + receiptId
                + "/lines/" + receiptLineId + "/inventory-posting/retry")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(retry))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lines[0].inventoryPostingStatus").value("POSTED_UNVALUED"))
            .andExpect(jsonPath("$.lines[0].inventoryPostingNote").value(org.hamcrest.Matchers.containsString("later stock movements")));

        mvc.perform(get("/api/v1/staff/inventory/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].onHand").value(2000.0));
        mvc.perform(get("/api/v1/staff/inventory/valuation/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].valuationStatus").value("UNVALUED"));
    }

    @Test
    void foreignCurrencyDeliveryPostsQuantityUnvaluedUntilDocumentedFxEvidenceIsProvided() throws Exception {
        String ingredientId = createIngredient("Imported cocoa", "G");
        testLocationId = createLocation("Dry store");
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Import Supplier", "Accounts", "import@example.test",
            "+49 30 555 0113", null, null, null));
        testPackId = createPack(ingredientId, supplier.getId().toString());
        String[] ids = createSubmittedOrder(supplier.getId().toString(), "USD").split("\\|");
        String orderId = ids[0], lineId = ids[1];

        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(receiveBody("po-stock-receipt-0002", lineId, "1.5", "")))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].lines[0].inventoryPostingStatus").value("POSTED_UNVALUED"));
        mvc.perform(get("/api/v1/staff/inventory/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].onHand").value(1500.0));
        mvc.perform(get("/api/v1/staff/inventory/valuation/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].valuationStatus").value("UNVALUED"));

        String retry = "{\"exchangeRateToBase\":0.9,\"exchangeRateDate\":\"" + LocalDate.now()
            + "\",\"exchangeRateSource\":\"Documented supplier invoice FX rate\"}";
        String receiptId = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")))
            .andReturn().getResponse().getContentAsString()).get(0).get("id").asText();
        String receiptLineId = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")))
            .andReturn().getResponse().getContentAsString()).get(0).get("lines").get(0).get("id").asText();

        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts/" + receiptId
                + "/lines/" + receiptLineId + "/inventory-posting/retry")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(retry))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lines[0].inventoryPostingStatus").value("POSTED_VALUED"))
            .andExpect(jsonPath("$.lines[0].inventoryBaseCurrency").value("EUR"))
            .andExpect(jsonPath("$.lines[0].inventoryBaseValue").value(27.0));

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].inventoryValue").value(27.0));
        // Retry only values the original movement; it must not create another stock receipt.
        mvc.perform(get("/api/v1/staff/inventory/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].onHand").value(1500.0));
    }

    @Test
    void missingActualCostKeepsDeliveryUnvaluedAndRetryValuesWithoutAddingStockAgain() throws Exception {
        String ingredientId = createIngredient("Unpriced delivered tea", "G");
        testLocationId = createLocation("Tea storage");
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Tea Supplier", "Accounts", "tea@example.test",
            "+49 30 555 0115", null, null, null));
        testPackId = createPack(ingredientId, supplier.getId().toString());
        String[] ids = createSubmittedOrder(supplier.getId().toString(), "EUR").split("\\|");
        String orderId = ids[0], lineId = ids[1];
        String deliveryPayload = receiveBody("po-stock-receipt-0004", lineId, "1.5", "")
            .replace(",\"actualUnitPrice\":20.00", "");
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(deliveryPayload))
            .andExpect(status().isCreated());

        JsonNode history = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String receiptId = history.get(0).get("id").asText();
        String receiptLineId = history.get(0).get("lines").get(0).get("id").asText();
        org.junit.jupiter.api.Assertions.assertTrue(history.get(0).get("lines").get(0).get("actualUnitPrice").isNull());

        mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].lines[0].inventoryPostingStatus").value("POSTED_UNVALUED"));
        mvc.perform(get("/api/v1/staff/inventory/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].onHand").value(1500.0));

        String retry = "{\"actualUnitPrice\":20.00}";
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts/" + receiptId
                + "/lines/" + receiptLineId + "/inventory-posting/retry")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(retry))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lines[0].inventoryPostingStatus").value("POSTED_VALUED"))
            .andExpect(jsonPath("$.lines[0].inventoryBaseValue").value(30.0));
        mvc.perform(get("/api/v1/staff/inventory/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].onHand").value(1500.0));
    }

    @Test
    void failedInventoryPostingKeepsDeliveryAndCanBeRetriedAfterInventoryRecovers() throws Exception {
        String ingredientId = createIngredient("Recovery coffee", "G");
        testLocationId = createLocation("Recovery storage");
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Recovery Supplier", "Accounts", "recovery@example.test",
            "+49 30 555 0116", null, null, null));
        testPackId = createPack(ingredientId, supplier.getId().toString());
        String[] ids = createSubmittedOrder(supplier.getId().toString(), "EUR").split("\\|");
        String orderId = ids[0], lineId = ids[1];

        mvc.perform(patch("/api/v1/staff/inventory/ingredients/" + ingredientId + "/active")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
            .andExpect(status().isOk());

        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(receiveBody("po-stock-receipt-0005", lineId, "1.5", "")))
            .andExpect(status().isCreated());

        JsonNode history = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String receiptId = history.get(0).get("id").asText();
        String receiptLineId = history.get(0).get("lines").get(0).get("id").asText();
        org.junit.jupiter.api.Assertions.assertEquals("FAILED",
            history.get(0).get("lines").get(0).get("inventoryPostingStatus").asText());
        org.junit.jupiter.api.Assertions.assertTrue(history.get(0).get("lines").get(0)
            .get("inventoryPostingNote").asText().length() > 0);

        mvc.perform(patch("/api/v1/staff/inventory/ingredients/" + ingredientId + "/active")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":true}"))
            .andExpect(status().isOk());

        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts/" + receiptId
                + "/lines/" + receiptLineId + "/inventory-posting/retry")
                .with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lines[0].inventoryPostingStatus").value("POSTED_VALUED"))
            .andExpect(jsonPath("$.lines[0].inventoryBaseValue").value(30.0));

        mvc.perform(get("/api/v1/staff/inventory/balances").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].onHand").value(1500.0));
        mvc.perform(get("/api/v1/staff/inventory/movements").with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }
}
