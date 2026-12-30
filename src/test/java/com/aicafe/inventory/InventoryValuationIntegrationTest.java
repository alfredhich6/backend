package com.aicafe.inventory;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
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
