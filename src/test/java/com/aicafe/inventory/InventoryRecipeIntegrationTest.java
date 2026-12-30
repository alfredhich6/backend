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
class InventoryRecipeIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("recipe-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("recipe-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void createsAppendOnlyRecipeVersionsLinkedToMenuItems() throws Exception {
        String flourId = createIngredient("Flour", "G");
        String milkId = createIngredient("Milk", "ML");
        String menuItemId = createMenuItem("Pancake");

        mvc.perform(post("/api/v1/staff/inventory/recipes")
                .with(user("recipe-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(recipe(menuItemId, "10", flourId, "1500", milkId, "2000")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.version").value(1))
            .andExpect(jsonPath("$.menuItemName").value("Pancake"))
            .andExpect(jsonPath("$.yieldQuantity").value(10))
            .andExpect(jsonPath("$.yieldUnit").value("EACH"))
            .andExpect(jsonPath("$.lines.length()").value(2))
            .andExpect(jsonPath("$.lines[0].ingredientName").value("Flour"))
            .andExpect(jsonPath("$.lines[0].baseUnit").value("G"))
            .andExpect(jsonPath("$.lines[0].quantityBase").value(1500));

        mvc.perform(post("/api/v1/staff/inventory/recipes")
                .with(user("recipe-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(recipe(menuItemId, "12", flourId, "1800", milkId, "2400")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.version").value(2));

        mvc.perform(get("/api/v1/staff/inventory/recipes/menu-items/" + menuItemId)
                .with(user("recipe-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].version").value(2))
            .andExpect(jsonPath("$[1].version").value(1))
            .andExpect(jsonPath("$[1].lines[0].quantityBase").value(1500));

        mvc.perform(get("/api/v1/staff/inventory/recipes")
                .with(user("recipe-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void rejectsDuplicateOrInactiveIngredientsAndNonManagerAccess() throws Exception {
        String ingredientId = createIngredient("Butter", "G");
        String menuItemId = createMenuItem("Croissant");

        mvc.perform(patch("/api/v1/staff/inventory/ingredients/" + ingredientId + "/active")
                .with(user("recipe-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
            .andExpect(status().isOk());

        mvc.perform(post("/api/v1/staff/inventory/recipes")
                .with(user("recipe-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(recipe(menuItemId, "1", ingredientId, "20", null, null)))
            .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/staff/inventory/recipes")
                .with(user("recipe-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"menuItemId":"%s","yieldQuantity":1,"lines":[
                      {"ingredientId":"%s","quantityBase":10},
                      {"ingredientId":"%s","quantityBase":20}
                    ]}
                    """.formatted(menuItemId, ingredientId, ingredientId)))
            .andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/staff/inventory/recipes")
                .with(user("recipe-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
    }

    private String createIngredient(String name, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("recipe-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"baseUnit\":\"" + unit + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createMenuItem(String name) throws Exception {
        MvcResult category = mvc.perform(post("/api/v1/staff/menu/categories")
                .with(user("recipe-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Recipe category\",\"sortOrder\":0,\"active\":true}"))
            .andExpect(status().isCreated()).andReturn();
        String categoryId = mapper.readTree(category.getResponse().getContentAsString()).get("id").asText();
        MvcResult item = mvc.perform(post("/api/v1/staff/menu/items")
                .with(user("recipe-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"categoryId":"%s","name":"%s","description":null,"price":5.00,"available":true}
                    """.formatted(categoryId, name)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(item.getResponse().getContentAsString()).get("id").asText();
    }

    private String recipe(String menuItemId, String yield, String ingredient1, String quantity1,
            String ingredient2, String quantity2) {
        if (ingredient2 == null) {
            return """
                {"menuItemId":"%s","yieldQuantity":%s,"notes":"Test batch","lines":[
                  {"ingredientId":"%s","quantityBase":%s}
                ]}
                """.formatted(menuItemId, yield, ingredient1, quantity1);
        }
        return """
            {"menuItemId":"%s","yieldQuantity":%s,"notes":"Test batch","lines":[
              {"ingredientId":"%s","quantityBase":%s},
              {"ingredientId":"%s","quantityBase":%s}
            ]}
            """.formatted(menuItemId, yield, ingredient1, quantity1, ingredient2, quantity2);
    }
}
