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
class InventoryMasterDataIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("inventory-owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("inventory-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void inventoryMasterDataIsManagerOnly() throws Exception {
        mvc.perform(get("/api/v1/staff/inventory/ingredients")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/staff/inventory/ingredients").with(user("inventory-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff/inventory/locations").with(user("inventory-owner").roles("MANAGER")))
            .andExpect(status().isOk());
    }

    @Test
    void createsIngredientsAndLocationsAndAllowsSafeDeactivation() throws Exception {
        MvcResult ingredientResult = mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("inventory-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Espresso beans","baseUnit":"KG","notes":"House blend"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.baseUnit").value("KG"))
            .andExpect(jsonPath("$.active").value(true))
            .andReturn();
        JsonNode ingredient = mapper.readTree(ingredientResult.getResponse().getContentAsString());

        mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("inventory-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"ESPRESSO BEANS","baseUnit":"KG"}
                    """))
            .andExpect(status().isConflict());

        mvc.perform(patch("/api/v1/staff/inventory/ingredients/" + ingredient.get("id").asText() + "/active")
                .with(user("inventory-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"active":false}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mvc.perform(post("/api/v1/staff/inventory/locations")
                .with(user("inventory-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Main kitchen","description":"Dry and chilled storage"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.name").value("Main kitchen"))
            .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void rejectsUnsupportedIngredientUnitsAndDuplicateLocations() throws Exception {
        mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("inventory-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Milk","baseUnit":"CUP"}
                    """))
            .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/staff/inventory/locations")
                .with(user("inventory-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Cold room"}
                    """))
            .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/staff/inventory/locations")
                .with(user("inventory-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"cold room"}
                    """))
            .andExpect(status().isConflict());
    }
}
