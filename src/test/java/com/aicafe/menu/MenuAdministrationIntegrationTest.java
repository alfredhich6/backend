package com.aicafe.menu;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class MenuAdministrationIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv().getOrDefault("TEST_DATABASE_URL",
            "jdbc:postgresql://localhost:5432/aicafe_test"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "cafe_test"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "cafe_test"));
    }

    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired MenuCategoryRepository categories;
    @Autowired MenuItemRepository items;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE TABLE cafe_order_items, cafe_orders, menu_items, menu_categories, staff_users CASCADE");
        jdbc.execute("DELETE FROM cafe_setup_state");
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    @Test
    void staffCannotManageMenuAndAnonymousCannotReadManagerMenu() throws Exception {
        mvc.perform(get("/api/v1/staff/menu/categories")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/staff/menu/categories").with(user("staff").roles("STAFF")))
            .andExpect(status().isForbidden());
    }

    @Test
    void managerCanCreateAndUpdateCategoriesAndItems() throws Exception {
        String category = mvc.perform(post("/api/v1/staff/menu/categories").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Coffee\",\"sortOrder\":10,\"active\":true}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.name").value("Coffee"))
            .andReturn().getResponse().getContentAsString();
        String categoryId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(category).get("id").asText();

        String item = mvc.perform(post("/api/v1/staff/menu/items").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"categoryId\":\"" + categoryId + "\",\"name\":\"Flat White\",\"description\":\"Double espresso and milk\",\"price\":3.50,\"available\":true}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.name").value("Flat White"))
            .andExpect(jsonPath("$.price").value(3.50))
            .andReturn().getResponse().getContentAsString();
        String itemId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(item).get("id").asText();

        mvc.perform(put("/api/v1/staff/menu/categories/" + categoryId).with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\\"name\\":\\"Espresso\\",\\"sortOrder\\":11,\\"active\\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Espresso"));

        mvc.perform(put("/api/v1/staff/menu/items/" + itemId).with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\\"categoryId\\":\\"" + categoryId + "\\",\\"name\\":\\"Cappuccino\\",\\"description\\":\\"Espresso with steamed milk\\",\\"price\\":4.00,\\"available\\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Cappuccino"));

        mvc.perform(patch("/api/v1/staff/menu/items/" + itemId + "/availability")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));

        mvc.perform(get("/api/v1/menu/items"))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void categoryNamesAreUniqueIgnoringCase() throws Exception {
        mvc.perform(post("/api/v1/staff/menu/categories").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Coffee\",\"sortOrder\":1,\"active\":true}"))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/staff/menu/categories").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"COFFEE\",\"sortOrder\":2,\"active\":true}"))
            .andExpect(status().isConflict());
    }

    @Test
    void invalidPriceAndInactiveCategoryAreRejected() throws Exception {
        MenuCategory inactive = categories.saveAndFlush(new MenuCategory("Seasonal", 20, false));
        mvc.perform(post("/api/v1/staff/menu/items").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"categoryId\":\"" + inactive.getId() + "\",\"name\":\"Soup\",\"description\":\"\",\"price\":2.00,\"available\":true}"))
            .andExpect(status().isConflict());

        MenuCategory active = categories.saveAndFlush(new MenuCategory("Bakery", 30, true));
        mvc.perform(post("/api/v1/staff/menu/items").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"categoryId\":\"" + active.getId() + "\",\"name\":\"Cake\",\"description\":\"\",\"price\":-1.00,\"available\":true}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void publicMenuExcludesUnavailableItemsAndInactiveCategories() throws Exception {
        MenuCategory active = categories.saveAndFlush(new MenuCategory("Tea", 1, true));
        MenuCategory inactive = categories.saveAndFlush(new MenuCategory("Hidden", 2, false));
        items.saveAndFlush(new MenuItem(active, "Green Tea", null, new BigDecimal("2.50"), true));
        items.saveAndFlush(new MenuItem(active, "Sold Out", null, new BigDecimal("2.00"), false));
        items.saveAndFlush(new MenuItem(inactive, "Hidden Drink", null, new BigDecimal("1.50"), true));

        mvc.perform(get("/api/v1/menu/items")).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].name").value("Green Tea"))
            .andExpect(jsonPath("$.length()").value(1));
    }
}
