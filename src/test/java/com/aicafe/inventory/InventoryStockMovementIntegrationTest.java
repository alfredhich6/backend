package com.aicafe.inventory;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
class InventoryStockMovementIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("stock-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("stock-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void receivesTransfersWastesAndCountsWithoutAllowingNegativeStock() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Stock Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Coffee beans", "G");
        String kitchenId = createLocation("Main kitchen");
        String barId = createLocation("Coffee bar");
        String packId = createPack(ingredientId, supplier.getId().toString(), "10 kg bag", 10, "KG");
        String newerPriceId = createPrice(packId);
        String priceId = createPrice(packId);
        String secondPackId = createPack(ingredientId, supplier.getId().toString(), "5 kg bag", 5, "KG");
        String unrelatedPriceId = createPrice(secondPackId);
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
                    """.formatted(UUID.randomUUID(), packId, unrelatedPriceId, kitchenId)))
            .andExpect(status().isBadRequest());
        UUID receiptRequest = UUID.randomUUID();
        String receipt = """
            {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":2,"reference":"DELIVERY-001"}
            """.formatted(receiptRequest, packId, priceId, kitchenId);

        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(receipt))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$[0].movementType").value("RECEIPT"))
            .andExpect(jsonPath("$[0].quantityBase").value(20000.0))
            .andExpect(jsonPath("$[0].recordedBy").value("stock-manager"))
            .andExpect(jsonPath("$[0].purchasePriceId").value(priceId))
            .andExpect(jsonPath("$[0].purchasePriceCurrency").value("EUR"))
            .andExpect(jsonPath("$[0].purchasePricePerPack").value(25.0))
            .andExpect(jsonPath("$[0].purchasePriceInvoiceReference").value("INV-PRICE-001"));

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].valuationStatus").value("VALUED"))
            .andExpect(jsonPath("$[0].currency").value("EUR"))
            .andExpect(jsonPath("$[0].onHand").value(20000.0))
            .andExpect(jsonPath("$[0].inventoryValue").value(50.0))
            .andExpect(jsonPath("$[0].averageUnitCost").value(0.0025));

        // Reusing the request ID with a different supplier-price link must not silently replay a different payload.
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":2,"reference":"DELIVERY-001"}
                    """.formatted(receiptRequest, packId, newerPriceId, kitchenId)))
            .andExpect(status().isConflict());

        // A retry with the same request ID and payload returns the original receipt instead of adding stock twice.
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(receipt))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$[0].quantityBase").value(20000.0));

        mvc.perform(post("/api/v1/staff/inventory/waste")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","quantityBase":500,"reason":"Spillage"}
                    """.formatted(UUID.randomUUID(), ingredientId, kitchenId)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$[0].quantityBase").value(-500.0));

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].inventoryValue").value(48.75))
            .andExpect(jsonPath("$[0].averageUnitCost").value(0.0025));

        mvc.perform(post("/api/v1/staff/inventory/transfers")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","sourceLocationId":"%s","destinationLocationId":"%s","quantityBase":2000,"reason":"Move stock to service bar"}
                    """.formatted(UUID.randomUUID(), ingredientId, kitchenId, barId)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.length()").value(2));

        MvcResult valuationResult = mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andReturn();
        JsonNode valuationRows = mapper.readTree(valuationResult.getResponse().getContentAsString());
        assertEquals(5.0, valuationForLocation(valuationRows, barId).path("inventoryValue").asDouble(), 0.000001);
        assertEquals(43.75, valuationForLocation(valuationRows, kitchenId).path("inventoryValue").asDouble(), 0.000001);

        mvc.perform(post("/api/v1/staff/inventory/counts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","countedQuantityBase":17250,"reason":"Weekly physical count"}
                    """.formatted(UUID.randomUUID(), ingredientId, kitchenId)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$[0].quantityBase").value(-250.0))
            .andExpect(jsonPath("$[0].countedQuantityBase").value(17250.0));

        mvc.perform(post("/api/v1/staff/inventory/waste")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","quantityBase":18000,"reason":"Invalid excessive waste"}
                    """.formatted(UUID.randomUUID(), ingredientId, kitchenId)))
            .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/staff/inventory/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].onHand").value(2000.0))
            .andExpect(jsonPath("$[1].onHand").value(17250.0));

        mvc.perform(get("/api/v1/staff/inventory/movements")
                .param("ingredientId", ingredientId)
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(5));
    }

    @Test
    void manualReceiptsWorkWithoutAnySupplierOrPurchasePackAndUseMovingWeightedAverage() throws Exception {
        String ingredientId = createIngredient("Manual coffee beans", "G");
        String locationId = createLocation("Manual main storage");
        UUID firstRequest = UUID.randomUUID();
        String firstReceipt = """
            {"requestId":"%s","ingredientId":"%s","locationId":"%s","quantityBase":2000,
             "totalValue":40.00,"reference":"CASH-RECEIPT-001","reason":"Manually recorded delivery"}
            """.formatted(firstRequest, ingredientId, locationId);

        mvc.perform(post("/api/v1/staff/inventory/manual-receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(firstReceipt))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$[0].movementType").value("RECEIPT"))
            .andExpect(jsonPath("$[0].quantityBase").value(2000.0))
            .andExpect(jsonPath("$[0].purchasePackId").value(nullValue()))
            .andExpect(jsonPath("$[0].supplierName").value(nullValue()));

        mvc.perform(post("/api/v1/staff/inventory/manual-receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(firstReceipt))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$[0].quantityBase").value(2000.0));

        mvc.perform(post("/api/v1/staff/inventory/manual-receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(firstReceipt.replace("40.00", "60.00")))
            .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/staff/inventory/manual-receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","quantityBase":2000,
                     "totalValue":48.00,"reference":"CASH-RECEIPT-002","reason":"Second manually recorded delivery"}
                    """.formatted(UUID.randomUUID(), ingredientId, locationId)))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/inventory/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].onHand").value(4000.0));

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].valuationStatus").value("VALUED"))
            .andExpect(jsonPath("$[0].onHand").value(4000.0))
            .andExpect(jsonPath("$[0].inventoryValue").value(88.0))
            .andExpect(jsonPath("$[0].averageUnitCost").value(0.022));

        mvc.perform(get("/api/v1/staff/inventory/valuation/events")
                .param("ingredientId", ingredientId).param("locationId", locationId)
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void manualReceiptWithoutKnownCostAddsPhysicalStockButDoesNotInventValuation() throws Exception {
        String ingredientId = createIngredient("Unpriced manual cocoa", "G");
        String locationId = createLocation("Unpriced stock room");

        mvc.perform(post("/api/v1/staff/inventory/manual-receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","quantityBase":1500,
                     "reference":"DELIVERY-NO-INVOICE","reason":"Physical stock received; cost not available"}
                    """.formatted(UUID.randomUUID(), ingredientId, locationId)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$[0].movementType").value("RECEIPT"))
            .andExpect(jsonPath("$[0].quantityBase").value(1500.0));

        mvc.perform(get("/api/v1/staff/inventory/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].onHand").value(1500.0));

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].valuationStatus").value("UNVALUED"))
            .andExpect(jsonPath("$[0].inventoryValue").value(nullValue()))
            .andExpect(jsonPath("$[0].averageUnitCost").value(nullValue()));
    }

    @Test
    void successivePricedReceiptsBlendUsingMovingWeightedAverage() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Average Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Weighted coffee", "G");
        String locationId = createLocation("Weighted stock");
        String packId = createPack(ingredientId, supplier.getId().toString(), "10 kg bag", 10, "KG");
        String firstPrice = createPrice(packId, "EUR", "25.00");
        String secondPrice = createPrice(packId, "EUR", "30.00");

        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":2}
                    """.formatted(UUID.randomUUID(), packId, firstPrice, locationId)))
            .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
                    """.formatted(UUID.randomUUID(), packId, secondPrice, locationId)))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].valuationStatus").value("VALUED"))
            .andExpect(jsonPath("$[0].onHand").value(30000.0))
            .andExpect(jsonPath("$[0].inventoryValue").value(80.0))
            .andExpect(jsonPath("$[0].averageUnitCost").value(0.002666667));
    }

    @Test
    void physicalCountGainRemainsUnvaluedAndLaterCountLossUsesKnownAverage() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Count Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Counted flour", "G");
        String locationId = createLocation("Count store");
        String packId = createPack(ingredientId, supplier.getId().toString(), "10 kg bag", 10, "KG");
        String priceId = createPrice(packId, "EUR", "25.00");

        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
                    """.formatted(UUID.randomUUID(), packId, priceId, locationId)))
            .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/staff/inventory/counts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","countedQuantityBase":12000,"reason":"Count found extra sealed stock"}
                    """.formatted(UUID.randomUUID(), ingredientId, locationId)))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].valuationStatus").value("OUT_OF_SYNC"))
            .andExpect(jsonPath("$[0].inventoryValue").value(nullValue()))
            .andExpect(jsonPath("$[0].averageUnitCost").value(nullValue()));

        // A later count below the known-valued quantity removes only the known valued
        // portion at its existing average; the earlier count gain was never priced.
        mvc.perform(post("/api/v1/staff/inventory/counts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","countedQuantityBase":8000,"reason":"Follow-up verified count"}
                    """.formatted(UUID.randomUUID(), ingredientId, locationId)))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].valuationStatus").value("VALUED"))
            .andExpect(jsonPath("$[0].onHand").value(8000.0))
            .andExpect(jsonPath("$[0].inventoryValue").value(20.0))
            .andExpect(jsonPath("$[0].averageUnitCost").value(0.0025));

        mvc.perform(post("/api/v1/staff/inventory/counts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","countedQuantityBase":0,"reason":"Full stocktake found no remaining stock"}
                    """.formatted(UUID.randomUUID(), ingredientId, locationId)))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].valuationStatus").value("VALUED"))
            .andExpect(jsonPath("$[0].onHand").value(0.0))
            .andExpect(jsonPath("$[0].inventoryValue").value(0.0));
    }

    @Test
    void foreignCurrencyReceiptRequiresAndAuditsManualExchangeRate() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("FX Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Imported cocoa", "G");
        String locationId = createLocation("Imported goods");
        String packId = createPack(ingredientId, supplier.getId().toString(), "1 kg pack", 1, "KG");
        String priceId = createPrice(packId, "USD", "20.00");
        LocalDate rateDate = LocalDate.now().minusDays(1);

        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
                    """.formatted(UUID.randomUUID(), packId, priceId, locationId)))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].valuationStatus").value("UNVALUED"));

        String pricedIngredientId = createIngredient("Priced cocoa", "G");
        String pricedPackId = createPack(pricedIngredientId, supplier.getId().toString(), "1 kg priced pack", 1, "KG");
        String pricedPriceId = createPrice(pricedPackId, "USD", "20.00");
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1,
                     "exchangeRateToBase":0.92,"exchangeRateDate":"%s","exchangeRateSource":"Manager-entered invoice-date rate"}
                    """.formatted(UUID.randomUUID(), pricedPackId, pricedPriceId, locationId, rateDate)))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/inventory/valuation/events")
                .param("ingredientId", pricedIngredientId).param("locationId", locationId)
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].eventType").value("RECEIPT_VALUATION"))
            .andExpect(jsonPath("$[0].sourceCurrency").value("USD"))
            .andExpect(jsonPath("$[0].sourceAmount").value(20.0))
            .andExpect(jsonPath("$[0].exchangeRateToBase").value(0.92))
            .andExpect(jsonPath("$[0].exchangeRateDate").value(rateDate.toString()))
            .andExpect(jsonPath("$[0].baseAmount").value(18.4));

        mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void transferIntoUnvaluedDestinationDoesNotInventDestinationCost() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Transfer Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Unvalued transfer stock", "G");
        String sourceId = createLocation("Valued source");
        String destinationId = createLocation("Unvalued destination");
        String packId = createPack(ingredientId, supplier.getId().toString(), "10 kg bag", 10, "KG");
        String priceId = createPrice(packId, "EUR", "25.00");
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
                    """.formatted(UUID.randomUUID(), packId, priceId, sourceId)))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","locationId":"%s","packCount":1}
                    """.formatted(UUID.randomUUID(), packId, destinationId)))
            .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/staff/inventory/transfers")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","sourceLocationId":"%s","destinationLocationId":"%s","quantityBase":1000,"reason":"Move into stock with unknown opening cost"}
                    """.formatted(UUID.randomUUID(), ingredientId, sourceId, destinationId)))
            .andExpect(status().isCreated());

        MvcResult valuationResult = mvc.perform(get("/api/v1/staff/inventory/valuation/balances")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andReturn();
        JsonNode valuationRows = mapper.readTree(valuationResult.getResponse().getContentAsString());
        assertEquals("UNVALUED", valuationForLocation(valuationRows, destinationId).path("valuationStatus").asText());
        assertEquals("OUT_OF_SYNC", valuationForLocation(valuationRows, sourceId).path("valuationStatus").asText());
    }

    @Test
    void receiptRejectsPriceHistoryFromAnotherPurchasePack() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Second Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Sugar", "G");
        String locationId = createLocation("Dry store");
        String firstPack = createPack(ingredientId, supplier.getId().toString(), "5 kg bag", 5, "KG");
        String secondPack = createPack(ingredientId, supplier.getId().toString(), "10 kg bag", 10, "KG");
        String priceId = createPrice(firstPack);

        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
                    """.formatted(UUID.randomUUID(), secondPack, priceId, locationId)))
            .andExpect(status().isBadRequest());
    }

    @Test
    void valuedReceiptsAndWastePostBalancedInventoryJournalsButTransfersDoNot() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Ledger Inventory Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Ledger coffee beans", "G");
        String sourceId = createLocation("Ledger store");
        String destinationId = createLocation("Ledger bar");
        String packId = createPack(ingredientId, supplier.getId().toString(), "10 kg bag", 10, "KG");
        String priceId = createPrice(packId, "EUR", "25.00");
        String inventory = createAccount("1200", "Inventory asset", "ASSET");
        String receiptClearing = createAccount("2100", "Inventory receipt clearing", "LIABILITY");
        String shrinkage = createAccount("5200", "Inventory shrinkage", "EXPENSE");
        UUID receiptRequest = UUID.randomUUID();
        String receipt = """
            {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
            """.formatted(receiptRequest, packId, priceId, sourceId);
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(receipt))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(receipt))
            .andExpect(status().isCreated());

        MvcResult blockedRows = mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andReturn();
        JsonNode blockedPosting = mapper.readTree(blockedRows.getResponse().getContentAsString()).get(0);
        assertEquals("INVENTORY_ADJUSTMENT", blockedPosting.path("sourceType").asText());
        assertEquals("BLOCKED", blockedPosting.path("status").asText());

        createMapping("INVENTORY_ASSET", inventory);
        createMapping("INVENTORY_RECEIPT_CLEARING", receiptClearing);
        createMapping("INVENTORY_SHRINKAGE", shrinkage);
        String postingId = blockedPosting.path("id").asText();
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/" + postingId + "/retry")
                .with(user("stock-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/" + postingId + "/retry")
                .with(user("stock-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(get("/api/v1/staff/finance/accounting/source-postings/" + postingId + "/attempts")
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].outcome").value("BLOCKED"))
            .andExpect(jsonPath("$[1].outcome").value("POSTED"));

        MvcResult receiptJournals = mvc.perform(get("/api/v1/staff/finance/accounting/journals")
                .param("fromDate", LocalDate.now().toString()).param("toDate", LocalDate.now().toString())
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andReturn();
        JsonNode receiptJournal = mapper.readTree(receiptJournals.getResponse().getContentAsString()).get(0);
        assertEquals("INVENTORY_ADJUSTMENT", receiptJournal.path("sourceType").asText());
        assertEquals(25.0, receiptJournal.path("lines").get(0).path("debit").asDouble(), 0.000001);
        assertEquals(25.0, receiptJournal.path("lines").get(1).path("credit").asDouble(), 0.000001);

        mvc.perform(post("/api/v1/staff/inventory/waste")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","quantityBase":500,"reason":"Spillage"}
                    """.formatted(UUID.randomUUID(), ingredientId, sourceId)))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/staff/inventory/counts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","countedQuantityBase":9000,"reason":"Physical count"}
                    """.formatted(UUID.randomUUID(), ingredientId, sourceId)))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/staff/inventory/transfers")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","sourceLocationId":"%s","destinationLocationId":"%s","quantityBase":1000,"reason":"Move stock to bar"}
                    """.formatted(UUID.randomUUID(), ingredientId, sourceId, destinationId)))
            .andExpect(status().isCreated());

        MvcResult finalJournals = mvc.perform(get("/api/v1/staff/finance/accounting/journals")
                .param("fromDate", LocalDate.now().toString()).param("toDate", LocalDate.now().toString())
                .with(user("stock-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3)).andReturn();
        JsonNode rows = mapper.readTree(finalJournals.getResponse().getContentAsString());
        JsonNode countJournal = rows.get(0);
        assertEquals("INVENTORY_ADJUSTMENT", countJournal.path("sourceType").asText());
        assertEquals(1.25, countJournal.path("lines").get(0).path("debit").asDouble(), 0.000001);
        assertEquals(1.25, countJournal.path("lines").get(1).path("credit").asDouble(), 0.000001);
        JsonNode wasteJournal = rows.get(1);
        assertEquals("INVENTORY_ADJUSTMENT", wasteJournal.path("sourceType").asText());
        assertEquals(1.25, wasteJournal.path("lines").get(0).path("debit").asDouble(), 0.000001);
        assertEquals(1.25, wasteJournal.path("lines").get(1).path("credit").asDouble(), 0.000001);
    }

    @Test
    void stockMovementEndpointsRemainManagerOnly() throws Exception {
        mvc.perform(get("/api/v1/staff/inventory/balances")
                .with(user("stock-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/staff/inventory/counts")
                .with(user("stock-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"%s","ingredientId":"%s","locationId":"%s","countedQuantityBase":0,"reason":"Count"}
                    """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())))
            .andExpect(status().isForbidden());
    }

    private String createAccount(String code, String name, String type) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/finance/accounting/accounts")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"type\":\"" + type + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private void createMapping(String key, String accountId) throws Exception {
        String body = "{\"mappingKey\":\"" + key + "\",\"accountId\":\"" + accountId
            + "\",\"effectiveFrom\":\"" + LocalDate.now() + "\",\"reason\":\"Inventory accounting test\",\"requestId\":\"" + UUID.randomUUID() + "\"}";
        mvc.perform(post("/api/v1/staff/finance/accounting/mappings")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated());
    }

    private JsonNode valuationForLocation(JsonNode rows, String locationId) {
        for (JsonNode row : rows) {
            if (locationId.equals(row.path("locationId").asText())) return row;
        }
        throw new AssertionError("No valuation balance returned for location " + locationId);
    }

    private String createIngredient(String name, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"baseUnit\":\"" + unit + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createLocation(String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/locations")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createPrice(String packId) throws Exception {
        return createPrice(packId, "EUR", "25.00");
    }

    private String createPrice(String packId, String currency, String amount) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/purchase-packs/" + packId + "/prices")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currency":"%s","pricePerPack":%s,"effectiveDate":"%s","invoiceReference":"INV-PRICE-001"}
                    """.formatted(currency, amount, java.time.LocalDate.now())))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createPack(String ingredientId, String supplierId, String label, int quantity, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/purchase-packs")
                .with(user("stock-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"ingredientId":"%s","supplierId":"%s","packLabel":"%s","packQuantity":%d,"packUnit":"%s"}
                    """.formatted(ingredientId, supplierId, label, quantity, unit)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }
}
