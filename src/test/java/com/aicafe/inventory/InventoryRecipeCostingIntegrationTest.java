package com.aicafe.inventory;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.finance.Supplier;
import com.aicafe.finance.SupplierRepository;
import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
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
class InventoryRecipeCostingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired CafeOrderRepository orders;
    @Autowired InventoryStockMovementRepository movements;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("recipe-cost-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("recipe-cost-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void calculatesLatestRecipeBatchAndPerUnitCostFromMovingAverageAtSelectedLocation() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Recipe cost supplier", null, null, null, null, null, null));
        String flourId = createIngredient("Cost flour", "G");
        String milkId = createIngredient("Cost milk", "ML");
        String locationId = createLocation("Recipe costing store");

        String flourPack = createPack(flourId, supplier.getId().toString(), "2 kg flour", 2, "KG");
        receive(flourPack, createPrice(flourPack, "EUR", "4.00"), locationId);

        String milkPack = createPack(milkId, supplier.getId().toString(), "3 L milk", 3, "L");
        String milkPrice = createPrice(milkPack, "EUR", "3.00");
        receive(milkPack, milkPrice, locationId);

        String menuItemId = createMenuItem("Pancake cost test");
        createRecipe(menuItemId, "10", flourId, "1500", milkId, "2000", locationId, locationId);

        mvc.perform(get("/api/v1/staff/inventory/valuation/recipe-costs")
                .param("locationId", locationId)
                .with(user("recipe-cost-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].menuItemName").value("Pancake cost test"))
            .andExpect(jsonPath("$[0].status").value("COSTED_ESTIMATE"))
            .andExpect(jsonPath("$[0].recipeVersion").value(1))
            .andExpect(jsonPath("$[0].lineCount").value(2))
            .andExpect(jsonPath("$[0].valuedLineCount").value(2))
            .andExpect(jsonPath("$[0].missingLineCount").value(0))
            .andExpect(jsonPath("$[0].costCoveragePercentage").value(100.0))
            .andExpect(jsonPath("$[0].estimatedBatchCost").value(5.0))
            .andExpect(jsonPath("$[0].estimatedCostPerMenuUnit").value(0.5))
            .andExpect(jsonPath("$[0].currency").value("EUR"))
            .andExpect(jsonPath("$[0].lines[0].averageUnitCost").value(0.002))
            .andExpect(jsonPath("$[0].lines[0].estimatedLineCost").value(3.0))
            .andExpect(jsonPath("$[0].lines[1].averageUnitCost").value(0.001))
            .andExpect(jsonPath("$[0].lines[1].estimatedLineCost").value(2.0));
    }

    @Test
    void incompleteValuationHidesRecipeTotalAndNoRecipeIsClearlyReported() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Incomplete recipe supplier", null, null, null, null, null, null));
        String flourId = createIngredient("Known flour", "G");
        String milkId = createIngredient("Unpriced milk", "ML");
        String locationId = createLocation("Incomplete costing store");

        String flourPack = createPack(flourId, supplier.getId().toString(), "2 kg flour", 2, "KG");
        receive(flourPack, createPrice(flourPack, "EUR", "4.00"), locationId);
        String milkPack = createPack(milkId, supplier.getId().toString(), "3 L milk", 3, "L");
        receive(milkPack, null, locationId);

        String recipeMenuItem = createMenuItem("Incomplete pancake");
        String noRecipeMenuItem = createMenuItem("Uncosted tea");
        createRecipe(recipeMenuItem, "10", flourId, "1500", milkId, "2000", locationId, locationId);

        MvcResult result = mvc.perform(get("/api/v1/staff/inventory/valuation/recipe-costs")
                .param("locationId", locationId)
                .with(user("recipe-cost-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andReturn();
        var rows = mapper.readTree(result.getResponse().getContentAsString());
        var recipeRow = findMenuItem(rows, recipeMenuItem);
        var noRecipeRow = findMenuItem(rows, noRecipeMenuItem);
        org.junit.jupiter.api.Assertions.assertEquals("INCOMPLETE_COST", recipeRow.path("status").asText());
        org.junit.jupiter.api.Assertions.assertEquals(1, recipeRow.path("valuedLineCount").asInt());
        org.junit.jupiter.api.Assertions.assertEquals(1, recipeRow.path("missingLineCount").asInt());
        org.junit.jupiter.api.Assertions.assertEquals(50.0, recipeRow.path("costCoveragePercentage").asDouble(), 0.000001);
        org.junit.jupiter.api.Assertions.assertTrue(recipeRow.path("estimatedBatchCost").isNull());
        org.junit.jupiter.api.Assertions.assertTrue(recipeRow.path("estimatedCostPerMenuUnit").isNull());
        org.junit.jupiter.api.Assertions.assertEquals("UNVALUED", recipeRow.path("lines").get(1).path("valuationStatus").asText());
        org.junit.jupiter.api.Assertions.assertEquals("NO_RECIPE", noRecipeRow.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(noRecipeRow.path("estimatedBatchCost").isNull());
    }


    @Test
    void recipeLinesUseTheirAssignedStockLocationsInsteadOfTheFallbackLocation() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Multi-location recipe supplier", null, null, null, null, null, null));
        String flourId = createIngredient("Location flour", "G");
        String milkId = createIngredient("Location milk", "ML");
        String fallbackLocationId = createLocation("Fallback prep store");
        String flourLocationId = createLocation("Flour dry store");

        String flourPack = createPack(flourId, supplier.getId().toString(), "Flour 2 kg", 2, "KG");
        receive(flourPack, createPrice(flourPack, "EUR", "4.00"), flourLocationId);
        String milkPack = createPack(milkId, supplier.getId().toString(), "Milk 3 L", 3, "L");
        receive(milkPack, createPrice(milkPack, "EUR", "3.00"), fallbackLocationId);

        String menuItemId = createMenuItem("Multi-location pancake");
        createRecipe(menuItemId, "10", flourId, "1500", milkId, "2000", flourLocationId, fallbackLocationId);

        mvc.perform(get("/api/v1/staff/inventory/valuation/recipe-costs")
                .param("locationId", fallbackLocationId)
                .with(user("recipe-cost-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].status").value("COSTED_ESTIMATE"))
            .andExpect(jsonPath("$[0].estimatedBatchCost").value(5.0))
            .andExpect(jsonPath("$[0].lines[0].stockLocationId").value(flourLocationId))
            .andExpect(jsonPath("$[0].lines[0].stockLocationName").value("Flour dry store"))
            .andExpect(jsonPath("$[0].lines[0].averageUnitCost").value(0.002))
            .andExpect(jsonPath("$[0].lines[1].stockLocationId").value(fallbackLocationId))
            .andExpect(jsonPath("$[0].lines[1].stockLocationName").value("Fallback prep store"));
    }

    @Test
    void recipeCostEstimateIsManagerOnlyAndRequiresAnActiveLocation() throws Exception {
        String locationId = createLocation("Protected recipe cost store");
        mvc.perform(get("/api/v1/staff/inventory/valuation/recipe-costs")
                .param("locationId", locationId)
                .with(user("recipe-cost-staff").roles("STAFF")))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/staff/inventory/valuation/recipe-costs")
                .param("locationId", UUID.randomUUID().toString())
                .with(user("recipe-cost-manager").roles("MANAGER")))
            .andExpect(status().isNotFound());
    }


    @Test
    void completingOrderAtomicallyIssuesRecipeIngredientsAndRecordsActualCogs() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Sale issue supplier", null, null, null, null, null, null));
        String flourId = createIngredient("Sale issue flour", "G");
        String milkId = createIngredient("Sale issue milk", "ML");
        String locationId = createLocation("Sale issue store");
        String flourPack = createPack(flourId, supplier.getId().toString(), "2 kg flour", 2, "KG");
        receive(flourPack, createPrice(flourPack, "EUR", "4.00"), locationId);
        String milkPack = createPack(milkId, supplier.getId().toString(), "3 L milk", 3, "L");
        receive(milkPack, createPrice(milkPack, "EUR", "3.00"), locationId);
        String menuItemId = createMenuItem("Sale issue pancake");
        createRecipe(menuItemId, "10", flourId, "1500", milkId, "2000", locationId, locationId);

        String orderId = placeOrder(menuItemId, 2);
        String orderPath = "/api/v1/staff/orders/" + orderId + "/status";
        advanceToReady(orderPath);
        completeUnpaid(orderPath)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.inventoryCostingStatus").value("POSTED"))
            .andExpect(jsonPath("$.inventoryCogsCurrency").value((Object) null))
            .andExpect(jsonPath("$.inventoryCogsAmount").value((Object) null))
            .andExpect(jsonPath("$.inventoryCostingNote").value((Object) null));

        MvcResult managerOrders = mvc.perform(get("/api/v1/staff/orders")
                .with(user("recipe-cost-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andReturn();
        var managerRows = mapper.readTree(managerOrders.getResponse().getContentAsString());
        var completedCostedOrder = java.util.stream.StreamSupport.stream(managerRows.spliterator(), false)
            .filter(row -> orderId.equals(row.path("id").asText())).findFirst().orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(1.0, completedCostedOrder.path("inventoryCogsAmount").asDouble(), 0.000001);
        org.junit.jupiter.api.Assertions.assertEquals("EUR", completedCostedOrder.path("inventoryCogsCurrency").asText());

        org.junit.jupiter.api.Assertions.assertEquals(0, new java.math.BigDecimal("1700")
            .compareTo(movements.balance(UUID.fromString(flourId), UUID.fromString(locationId))));
        org.junit.jupiter.api.Assertions.assertEquals(0, new java.math.BigDecimal("2600")
            .compareTo(movements.balance(UUID.fromString(milkId), UUID.fromString(locationId))));
        org.junit.jupiter.api.Assertions.assertEquals(2,
            jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movements WHERE movement_type = 'SALE_ISSUE'",
                Integer.class));
        org.junit.jupiter.api.Assertions.assertEquals(2,
            jdbc.queryForObject("SELECT COUNT(*) FROM inventory_valuation_events WHERE event_type = 'SALE_ISSUE'",
                Integer.class));
    }

    @Test
    void incompleteIngredientValuationIssuesPhysicalStockAndPostsOnlyKnownCogs() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Pending sale cost supplier", null, null, null, null, null, null));
        String flourId = createIngredient("Pending sale flour", "G");
        String milkId = createIngredient("Unvalued sale milk", "ML");
        String locationId = createLocation("Pending sale store");
        String flourPack = createPack(flourId, supplier.getId().toString(), "2 kg flour", 2, "KG");
        receive(flourPack, createPrice(flourPack, "EUR", "4.00"), locationId);
        String milkPack = createPack(milkId, supplier.getId().toString(), "3 L milk", 3, "L");
        receive(milkPack, null, locationId);
        String menuItemId = createMenuItem("Pending sale pancake");
        createRecipe(menuItemId, "10", flourId, "1500", milkId, "2000", locationId, locationId);

        String orderId = placeOrder(menuItemId, 2);
        String orderPath = "/api/v1/staff/orders/" + orderId + "/status";
        advanceToReady(orderPath);
        completeUnpaid(orderPath)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.inventoryCostingStatus").value("PARTIALLY_COSTED"))
            .andExpect(jsonPath("$.inventoryCostingNote").value(org.hamcrest.Matchers.containsString("valuation is UNVALUED")))
            .andExpect(jsonPath("$.inventoryCostingRetryable").value(false));
        assertManagerOrderCogs(orderId, "0.6", "EUR");

        org.junit.jupiter.api.Assertions.assertEquals(2,
            jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movements WHERE movement_type = 'SALE_ISSUE'",
                Integer.class));
        org.junit.jupiter.api.Assertions.assertEquals(1,
            jdbc.queryForObject("SELECT COUNT(*) FROM inventory_valuation_events WHERE event_type = 'SALE_ISSUE'",
                Integer.class));
        org.junit.jupiter.api.Assertions.assertEquals(0, new java.math.BigDecimal("1700")
            .compareTo(movements.balance(UUID.fromString(flourId), UUID.fromString(locationId))));
        org.junit.jupiter.api.Assertions.assertEquals(0, new java.math.BigDecimal("2600")
            .compareTo(movements.balance(UUID.fromString(milkId), UUID.fromString(locationId))));
    }

    @Test
    void insufficientStockIssuesOnlyAvailableQuantityAndLeavesNoNegativeBalance() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Short stock supplier", null, null, null, null, null, null));
        String flourId = createIngredient("Short flour", "G");
        String milkId = createIngredient("Short milk", "ML");
        String locationId = createLocation("Short stock store");
        String flourPack = createPack(flourId, supplier.getId().toString(), "2 kg flour", 2, "KG");
        receive(flourPack, createPrice(flourPack, "EUR", "4.00"), locationId);
        String milkPack = createPack(milkId, supplier.getId().toString(), "3 L milk", 3, "L");
        receive(milkPack, createPrice(milkPack, "EUR", "3.00"), locationId);
        String menuItemId = createMenuItem("Short stock pancake");
        createRecipe(menuItemId, "10", flourId, "1500", milkId, "2000", locationId, locationId);

        String orderId = placeOrder(menuItemId, 20);
        String orderPath = "/api/v1/staff/orders/" + orderId + "/status";
        advanceToReady(orderPath);
        completeUnpaid(orderPath)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.inventoryCostingStatus").value("PARTIALLY_COSTED"))
            .andExpect(jsonPath("$.inventoryCostingNote").value(org.hamcrest.Matchers.containsString("shortage was not deducted")))
            .andExpect(jsonPath("$.inventoryCostingNote").value(org.hamcrest.Matchers.containsString("estimated cost")))
            .andExpect(jsonPath("$.inventoryCostingRetryable").value(false));
        assertManagerOrderCogs(orderId, "10.0", "EUR");

        org.junit.jupiter.api.Assertions.assertEquals(0, new java.math.BigDecimal("0")
            .compareTo(movements.balance(UUID.fromString(flourId), UUID.fromString(locationId))));
        org.junit.jupiter.api.Assertions.assertEquals(0, new java.math.BigDecimal("0")
            .compareTo(movements.balance(UUID.fromString(milkId), UUID.fromString(locationId))));
        org.junit.jupiter.api.Assertions.assertEquals(2,
            jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movements WHERE movement_type = 'SALE_ISSUE'",
                Integer.class));
        org.junit.jupiter.api.Assertions.assertEquals(2,
            jdbc.queryForObject("SELECT COUNT(*) FROM inventory_valuation_events WHERE event_type = 'SALE_ISSUE'",
                Integer.class));
    }

    @Test
    void orderWithOneMissingRecipeStillIssuesOtherMenuItemsRecipe() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Mixed recipe supplier", null, null, null, null, null, null));
        String coffeeId = createIngredient("Mixed recipe coffee", "G");
        String locationId = createLocation("Mixed recipe store");
        String coffeePack = createPack(coffeeId, supplier.getId().toString(), "2 kg coffee", 2, "KG");
        receive(coffeePack, createPrice(coffeePack, "EUR", "44.00"), locationId);
        String cappuccinoId = createMenuItem("Mixed recipe cappuccino");
        String croissantId = createMenuItem("Mixed recipe croissant");
        createSingleLineRecipe(cappuccinoId, "1", coffeeId, "18", locationId);

        String orderId = placeOrderWithItems(cappuccinoId, 2, croissantId, 1);
        String orderPath = "/api/v1/staff/orders/" + orderId + "/status";
        advanceToReady(orderPath);
        completeUnpaid(orderPath)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.inventoryCostingStatus").value("PARTIALLY_COSTED"))
            .andExpect(jsonPath("$.inventoryCostingNote").value(org.hamcrest.Matchers.containsString("no recipe snapshot")));
        assertManagerOrderCogs(orderId, "0.792", "EUR");

        org.junit.jupiter.api.Assertions.assertEquals(0, new java.math.BigDecimal("1964")
            .compareTo(movements.balance(UUID.fromString(coffeeId), UUID.fromString(locationId))));
        org.junit.jupiter.api.Assertions.assertEquals(1,
            jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movements WHERE movement_type = 'SALE_ISSUE'",
                Integer.class));
    }


    private void assertManagerOrderCogs(String orderId, String expectedAmount, String expectedCurrency) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/staff/orders")
                .with(user("recipe-cost-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andReturn();
        var rows = mapper.readTree(result.getResponse().getContentAsString());
        var order = java.util.stream.StreamSupport.stream(rows.spliterator(), false)
            .filter(row -> orderId.equals(row.path("id").asText())).findFirst().orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(0,
            new java.math.BigDecimal(expectedAmount).compareTo(order.path("inventoryCogsAmount").decimalValue()));
        org.junit.jupiter.api.Assertions.assertEquals(expectedCurrency, order.path("inventoryCogsCurrency").asText());
    }

    private String placeOrder(String menuItemId, int quantity) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/orders")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"orderType":"TAKEAWAY","customerName":"Costed guest","items":[{"menuItemId":"%s","quantity":%d}]}
                    """.formatted(menuItemId, quantity)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String placeOrderWithItems(String firstMenuItemId, int firstQuantity,
            String secondMenuItemId, int secondQuantity) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/orders")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"orderType":"TAKEAWAY","customerName":"Mixed recipe guest","items":[
                      {"menuItemId":"%s","quantity":%d},
                      {"menuItemId":"%s","quantity":%d}
                    ]}
                    """.formatted(firstMenuItemId, firstQuantity, secondMenuItemId, secondQuantity)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private void advanceToReady(String path) throws Exception {
        for (String status : java.util.List.of("ACCEPTED", "PREPARING", "READY")) {
            mvc.perform(patch(path).with(user("recipe-cost-staff").roles("STAFF")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"" + status + "\"}"))
                .andExpect(status().isOk());
        }
    }

    private org.springframework.test.web.servlet.ResultActions completeUnpaid(String path) throws Exception {
        return mvc.perform(patch(path).with(user("recipe-cost-staff").roles("STAFF")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":false}}"));
    }

    private String createIngredient(String name, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"baseUnit\":\"" + unit + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createLocation(String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/locations")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"description\":null}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createMenuItem(String name) throws Exception {
        MvcResult category = mvc.perform(post("/api/v1/staff/menu/categories")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + " category\",\"sortOrder\":0,\"active\":true}"))
            .andExpect(status().isCreated()).andReturn();
        String categoryId = mapper.readTree(category.getResponse().getContentAsString()).get("id").asText();
        MvcResult item = mvc.perform(post("/api/v1/staff/menu/items")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"categoryId":"%s","name":"%s","description":null,"price":5.00,"available":true}
                    """.formatted(categoryId, name)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(item.getResponse().getContentAsString()).get("id").asText();
    }

    private String createPack(String ingredientId, String supplierId, String label, int quantity, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/purchase-packs")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"ingredientId":"%s","supplierId":"%s","packLabel":"%s","packQuantity":%d,"packUnit":"%s"}
                    """.formatted(ingredientId, supplierId, label, quantity, unit)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createPrice(String packId, String currency, String amount) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/purchase-packs/" + packId + "/prices")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currency":"%s","pricePerPack":%s,"effectiveDate":"%s","invoiceReference":"RECIPE-COST-001"}
                    """.formatted(currency, amount, java.time.LocalDate.now())))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private void receive(String packId, String priceId, String locationId) throws Exception {
        String body = priceId == null
            ? """
              {"requestId":"%s","purchasePackId":"%s","locationId":"%s","packCount":1}
              """.formatted(UUID.randomUUID(), packId, locationId)
            : """
              {"requestId":"%s","purchasePackId":"%s","purchasePriceId":"%s","locationId":"%s","packCount":1}
              """.formatted(UUID.randomUUID(), packId, priceId, locationId);
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated());
    }

    private void createSingleLineRecipe(String menuItemId, String yield, String ingredientId,
            String quantity, String locationId) throws Exception {
        mvc.perform(post("/api/v1/staff/inventory/recipes")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"menuItemId":"%s","yieldQuantity":%s,"notes":"Single ingredient test recipe","lines":[
                      {"ingredientId":"%s","quantityBase":%s,"stockLocationId":"%s"}
                    ]}
                    """.formatted(menuItemId, yield, ingredientId, quantity, locationId)))
            .andExpect(status().isCreated());
    }

    private void createRecipe(String menuItemId, String yield, String flourId, String flourQty,
            String milkId, String milkQty, String flourLocationId, String milkLocationId) throws Exception {
        mvc.perform(post("/api/v1/staff/inventory/recipes")
                .with(user("recipe-cost-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"menuItemId":"%s","yieldQuantity":%s,"notes":"Cost estimate recipe","lines":[
                      {"ingredientId":"%s","quantityBase":%s,"stockLocationId":"%s"},
                      {"ingredientId":"%s","quantityBase":%s,"stockLocationId":"%s"}
                    ]}
                    """.formatted(menuItemId, yield, flourId, flourQty, flourLocationId, milkId, milkQty, milkLocationId)))
            .andExpect(status().isCreated());
    }

    private com.fasterxml.jackson.databind.JsonNode findMenuItem(com.fasterxml.jackson.databind.JsonNode rows, String menuItemId) {
        for (var row : rows) if (menuItemId.equals(row.path("menuItemId").asText())) return row;
        throw new AssertionError("Recipe cost row not found for menu item " + menuItemId);
    }
}
