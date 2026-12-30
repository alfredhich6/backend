package com.aicafe.inventory;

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
class InventoryValuationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("valuation-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("valuation-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void initializesEurMovingAverageAndRecordsAnIdempotentOpeningValuation() throws Exception {
        mvc.perform(get("/api/v1/staff/inventory/valuation/settings")
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.costingMethod").value("MOVING_WEIGHTED_AVERAGE"))
            .andExpect(jsonPath("$.baseCurrency").value("EUR"));

        String ingredientId = createIngredient("Opening coffee", "G");
        String locationId = createLocation("Opening store");
        UUID requestId = UUID.randomUUID();
        String payload = """
            {"requestId":"%s","ingredientId":"%s","locationId":"%s","confirmedQuantity":0,"totalValue":0,"reason":"Initial stock valuation"}
            """.formatted(requestId, ingredientId, locationId);

        mvc.perform(post("/api/v1/staff/inventory/valuation/opening")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.currency").value("EUR"))
            .andExpect(jsonPath("$.valuationStatus").value("VALUED"))
            .andExpect(jsonPath("$.onHand").value(0))
            .andExpect(jsonPath("$.inventoryValue").value(0));

        // Exact retry replays the original event without creating a duplicate.
        mvc.perform(post("/api/v1/staff/inventory/valuation/opening")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.valuationStatus").value("VALUED"));

        // Reusing the same request ID with a different confirmed quantity is not an idempotent retry.
        mvc.perform(post("/api/v1/staff/inventory/valuation/opening")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","confirmedQuantity":1,"totalValue":0,"reason":"Initial stock valuation"}
                    """.formatted(requestId, ingredientId, locationId)))
            .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].valuationStatus").value("VALUED"));

        mvc.perform(get("/api/v1/staff/inventory/valuation/events")
                .param("ingredientId", ingredientId).param("locationId", locationId)
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].eventType").value("OPENING_VALUATION"))
            .andExpect(jsonPath("$[0].recordedBy").value("valuation-manager"));

        mvc.perform(post("/api/v1/staff/inventory/valuation/opening")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","confirmedQuantity":0,"totalValue":10,"reason":"Duplicate opening"}
                    """.formatted(UUID.randomUUID(), ingredientId, locationId)))
            .andExpect(status().isConflict());
    }

    @Test
    void ManagerCanChangeBaseCurrencyWithAuditedRateAndIdempotentReplay() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Currency Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Currency test coffee", "G");
        String locationId = createLocation("Currency test store");
        String packId = createPack(ingredientId, supplier.getId().toString(), "10 kg bag", 10, "KG");
        String priceId = createPrice(packId, "EUR", "25.00");
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
                    """.formatted(UUID.randomUUID(), packId, priceId, locationId)))
            .andExpect(status().isCreated());

        UUID changeRequestId = UUID.randomUUID();
        String changePayload = """
            {"requestId":"%s","expectedCurrentCurrency":"EUR","newCurrency":"USD",
             "exchangeRateToNewBase":1.10,"exchangeRateDate":"%s",
             "exchangeRateSource":"Manager-approved bank statement rate",
             "reason":"Café reporting base currency change"}
            """.formatted(changeRequestId, java.time.LocalDate.now());

        mvc.perform(post("/api/v1/staff/inventory/valuation/base-currency")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(changePayload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fromCurrency").value("EUR"))
            .andExpect(jsonPath("$.toCurrency").value("USD"))
            .andExpect(jsonPath("$.exchangeRateToNewBase").value(1.10))
            .andExpect(jsonPath("$.revaluedBalanceCount").value(1));

        mvc.perform(get("/api/v1/staff/inventory/valuation/settings")
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.baseCurrency").value("USD"))
            .andExpect(jsonPath("$.effectiveAt").isNotEmpty());

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].currency").value("USD"))
            .andExpect(jsonPath("$[0].inventoryValue").value(27.5))
            .andExpect(jsonPath("$[0].averageUnitCost").value(0.00275));

        MvcResult historyResult = mvc.perform(get("/api/v1/staff/inventory/valuation/events")
                .param("ingredientId", ingredientId).param("locationId", locationId)
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2)).andReturn();
        JsonNode valuationEvents = mapper.readTree(historyResult.getResponse().getContentAsString());
        JsonNode receiptEvent = findEvent(valuationEvents, "RECEIPT_VALUATION");
        JsonNode conversionEvent = findEvent(valuationEvents, "BASE_CURRENCY_REVALUATION");
        org.junit.jupiter.api.Assertions.assertEquals("EUR", receiptEvent.path("currency").asText());
        org.junit.jupiter.api.Assertions.assertEquals("EUR", receiptEvent.path("sourceCurrency").asText());
        org.junit.jupiter.api.Assertions.assertEquals("USD", conversionEvent.path("currency").asText());
        org.junit.jupiter.api.Assertions.assertEquals("EUR", conversionEvent.path("sourceCurrency").asText());
        org.junit.jupiter.api.Assertions.assertEquals(25.0, conversionEvent.path("sourceAmount").asDouble(), 0.000001);
        org.junit.jupiter.api.Assertions.assertEquals(1.10, conversionEvent.path("exchangeRateToBase").asDouble(), 0.000001);
        org.junit.jupiter.api.Assertions.assertEquals(27.5, conversionEvent.path("baseAmount").asDouble(), 0.000001);

        mvc.perform(get("/api/v1/staff/inventory/valuation/currency-changes")
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].fromCurrency").value("EUR"))
            .andExpect(jsonPath("$[0].toCurrency").value("USD"))
            .andExpect(jsonPath("$[0].recordedBy").value("valuation-manager"));

        // An exact retry is safe and cannot convert the already-converted value twice.
        mvc.perform(post("/api/v1/staff/inventory/valuation/base-currency")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(changePayload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.toCurrency").value("USD"));

        mvc.perform(get("/api/v1/staff/inventory/valuation/currency-changes")
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));

        mvc.perform(post("/api/v1/staff/inventory/valuation/base-currency")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(changePayload.replace("1.10", "1.20")))
            .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/staff/inventory/valuation/base-currency")
                .with(user("valuation-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(changePayload))
            .andExpect(status().isForbidden());
    }

    @Test
    void baseCurrencyChangeIsBlockedWhenAnyOnHandStockIsUnvaluedOrOutOfSync() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Unvalued Currency Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Currency mismatch flour", "G");
        String locationId = createLocation("Currency mismatch store");
        String packId = createPack(ingredientId, supplier.getId().toString(), "10 kg bag", 10, "KG");
        String priceId = createPrice(packId, "EUR", "20.00");
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
                    """.formatted(UUID.randomUUID(), packId, priceId, locationId)))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/staff/inventory/counts")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","countedQuantityBase":11000,"reason":"Found additional stock without cost evidence"}
                    """.formatted(UUID.randomUUID(), ingredientId, locationId)))
            .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/staff/inventory/valuation/base-currency")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","expectedCurrentCurrency":"EUR","newCurrency":"USD",
                     "exchangeRateToNewBase":1.10,"exchangeRateDate":"%s",
                     "exchangeRateSource":"Manager-approved rate sheet","reason":"Test conversion"}
                    """.formatted(UUID.randomUUID(), java.time.LocalDate.now())))
            .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/staff/inventory/valuation/settings")
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.baseCurrency").value("EUR"));
        mvc.perform(get("/api/v1/staff/inventory/valuation/currency-changes")
                .with(user("valuation-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void openingValuationRequiresExactCurrentStockAndManagerAuthorization() throws Exception {
        String ingredientId = createIngredient("Unvalued flour", "G");
        String locationId = createLocation("Dry store");
        mvc.perform(post("/api/v1/staff/inventory/valuation/opening")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","confirmedQuantity":1,"totalValue":5,"reason":"Wrong quantity"}
                    """.formatted(UUID.randomUUID(), ingredientId, locationId)))
            .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/staff/inventory/valuation/settings")
                .with(user("valuation-staff").roles("STAFF")))
            .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/staff/inventory/valuation/opening")
                .with(user("valuation-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","confirmedQuantity":0,"totalValue":0,"reason":"Not permitted"}
                    """.formatted(UUID.randomUUID(), ingredientId, locationId)))
            .andExpect(status().isForbidden());
    }

    private String createPack(String ingredientId, String supplierId, String label, int quantity, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/purchase-packs")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"ingredientId":"%s","supplierId":"%s","packLabel":"%s","packQuantity":%d,"packUnit":"%s"}
                    """.formatted(ingredientId, supplierId, label, quantity, unit)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createPrice(String packId, String currency, String amount) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/purchase-packs/" + packId + "/prices")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currency":"%s","pricePerPack":%s,"effectiveDate":"%s","invoiceReference":"INV-CURRENCY-001"}
                    """.formatted(currency, amount, java.time.LocalDate.now())))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private JsonNode findEvent(JsonNode events, String eventType) {
        for (JsonNode event : events) if (eventType.equals(event.path("eventType").asText())) return event;
        throw new AssertionError("Missing valuation event " + eventType);
    }

    private String createIngredient(String name, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"baseUnit\":\"" + unit + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        JsonNode node = mapper.readTree(result.getResponse().getContentAsString());
        return node.get("id").asText();
    }

    private String createLocation(String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/locations")
                .with(user("valuation-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }
}
