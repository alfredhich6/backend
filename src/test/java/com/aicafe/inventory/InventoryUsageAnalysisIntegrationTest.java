package com.aicafe.inventory;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
class InventoryUsageAnalysisIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired IngredientRepository ingredients;
    @Autowired InventoryLocationRepository locations;
    @Autowired InventoryStockMovementRepository movements;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("usage-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("usage-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void calculatesTheoreticalUsageFromOrderTimeRecipeSnapshotsAndReportsWasteAndCounts() throws Exception {
        String ingredientId = createIngredient("Flour", "G");
        String locationId = createLocation("Main kitchen");
        String menuItemId = createMenuItem("Pancake");

        createRecipe(menuItemId, ingredientId, "10", "1000");
        String firstOrder = createOrder(menuItemId, 2);
        createRecipe(menuItemId, ingredientId, "10", "500");
        String secondOrder = createOrder(menuItemId, 1);
        complete(firstOrder);
        complete(secondOrder);

        Ingredient ingredient = ingredients.findById(UUID.fromString(ingredientId)).orElseThrow();
        InventoryLocation location = locations.findById(UUID.fromString(locationId)).orElseThrow();
        movements.saveAndFlush(new InventoryStockMovement(UUID.randomUUID(), "a".repeat(64), ingredient,
            location, "WASTE", new BigDecimal("-50.000000000"), null, null, null, "Spillage", "usage-manager"));
        movements.saveAndFlush(new InventoryStockMovement(UUID.randomUUID(), "b".repeat(64), ingredient,
            location, "COUNT_ADJUSTMENT", new BigDecimal("10.000000000"), new BigDecimal("110.000000000"),
            null, null, "Physical count", "usage-manager"));

        String today = LocalDate.now(ZoneOffset.UTC).toString();
        mvc.perform(get("/api/v1/staff/inventory/usage-analysis")
                .param("fromDate", today).param("toDate", today).param("timeZone", "UTC")
                .with(user("usage-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedOrderCount").value(2))
            .andExpect(jsonPath("$.menuItemUnits").value(3))
            .andExpect(jsonPath("$.recipeMappedUnits").value(3))
            .andExpect(jsonPath("$.unmappedMenuItemUnits").value(0))
            .andExpect(jsonPath("$.theoreticalUsage.length()").value(1))
            .andExpect(jsonPath("$.theoreticalUsage[0].ingredientName").value("Flour"))
            .andExpect(jsonPath("$.theoreticalUsage[0].quantityBase").value(250.0))
            .andExpect(jsonPath("$.recordedWaste[0].quantityBase").value(50.0))
            .andExpect(jsonPath("$.countAdjustments[0].quantityBase").value(10.0));
    }

    @Test
    void keepsOrdersPlacedBeforeARecipeAsUnmappedAndRestrictsReportToManagers() throws Exception {
        String ingredientId = createIngredient("Milk", "ML");
        String menuItemId = createMenuItem("Latte");
        String orderId = createOrder(menuItemId, 1);
        createRecipe(menuItemId, ingredientId, "1", "250");
        complete(orderId);

        String today = LocalDate.now(ZoneOffset.UTC).toString();
        mvc.perform(get("/api/v1/staff/inventory/usage-analysis")
                .param("fromDate", today).param("toDate", today).param("timeZone", "UTC")
                .with(user("usage-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unmappedMenuItemUnits").value(1))
            .andExpect(jsonPath("$.unmappedOrderLineCount").value(1))
            .andExpect(jsonPath("$.theoreticalUsage.length()").value(0));

        mvc.perform(get("/api/v1/staff/inventory/usage-analysis")
                .param("fromDate", today).param("toDate", today).param("timeZone", "UTC")
                .with(user("usage-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
    }

    private String createIngredient(String name, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("usage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"baseUnit\":\"" + unit + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createLocation(String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/locations")
                .with(user("usage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createMenuItem(String name) throws Exception {
        MvcResult category = mvc.perform(post("/api/v1/staff/menu/categories")
                .with(user("usage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Usage category\",\"sortOrder\":0,\"active\":true}"))
            .andExpect(status().isCreated()).andReturn();
        String categoryId = mapper.readTree(category.getResponse().getContentAsString()).get("id").asText();
        MvcResult item = mvc.perform(post("/api/v1/staff/menu/items")
                .with(user("usage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"categoryId":"%s","name":"%s","description":null,"price":5.00,"available":true}
                    """.formatted(categoryId, name)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(item.getResponse().getContentAsString()).get("id").asText();
    }

    private void createRecipe(String menuItemId, String ingredientId, String yield, String quantity) throws Exception {
        mvc.perform(post("/api/v1/staff/inventory/recipes")
                .with(user("usage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"menuItemId":"%s","yieldQuantity":%s,"lines":[{"ingredientId":"%s","quantityBase":%s}]}
                    """.formatted(menuItemId, yield, ingredientId, quantity)))
            .andExpect(status().isCreated());
    }

    private String createOrder(String menuItemId, int quantity) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/orders")
                .with(user("usage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"orderType":"TAKEAWAY","customerName":"Usage test","items":[
                      {"menuItemId":"%s","quantity":%d}
                    ]}
                    """.formatted(menuItemId, quantity)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private void complete(String orderId) throws Exception {
        for (String status : new String[]{"ACCEPTED", "PREPARING", "READY"}) {
            mvc.perform(patch("/api/v1/staff/orders/" + orderId + "/status")
                    .with(user("usage-manager").roles("MANAGER")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"" + status + "\"}"))
                .andExpect(status().isOk());
        }
        mvc.perform(patch("/api/v1/staff/orders/" + orderId + "/status")
                .with(user("usage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":false}}"))
            .andExpect(status().isOk());
    }
}
