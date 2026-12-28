package com.aicafe.tables;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.OrderStatus;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.math.BigDecimal;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class TableServiceIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv().getOrDefault("TEST_DATABASE_URL",
            "jdbc:postgresql://localhost:5432/aicafe_test"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "cafe_test"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "cafe_test"));
    }

    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired CafeOrderRepository orders;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE TABLE cafe_orders, cafe_tables, staff_users CASCADE");
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("barista", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void anonymousCannotReadFloorPlan() throws Exception {
        mvc.perform(get("/api/v1/staff/tables")).andExpect(status().isUnauthorized());
    }

    @Test
    void staffCanCreateListAndUpdateTableServiceState() throws Exception {
        String response = mvc.perform(post("/api/v1/staff/tables").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"Patio 2\",\"seats\":4}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.label").value("Patio 2"))
            .andExpect(jsonPath("$.status").value("AVAILABLE"))
            .andReturn().getResponse().getContentAsString();

        String id = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(response).get("id").asText();

        mvc.perform(get("/api/v1/staff/tables").with(user("barista").roles("STAFF")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].seats").value(4));

        mvc.perform(patch("/api/v1/staff/tables/" + id + "/status")
                .with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"OCCUPIED\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OCCUPIED"));
    }

    @Test
    void duplicateLabelsAreRejectedWithoutCaseSensitivity() throws Exception {
        create("Window 1", 2);
        mvc.perform(post("/api/v1/staff/tables").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"window 1\",\"seats\":2}"))
            .andExpect(status().isConflict());
    }

    @Test
    void invalidSeatCountIsRejected() throws Exception {
        mvc.perform(post("/api/v1/staff/tables").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"Tiny table\",\"seats\":0}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void staffCanAssignActiveDineInOrderAndOccupiedTableCannotBeReleased() throws Exception {
        String tableJson = mvc.perform(post("/api/v1/staff/tables").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"label":"Window 1","seats":2}
                    """))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String tableId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(tableJson).get("id").asText();
        CafeOrder order = orders.saveAndFlush(new CafeOrder("DINE_IN", "Alex", new BigDecimal("8.50")));

        mvc.perform(patch("/api/v1/staff/orders/" + order.getPublicId() + "/table")
                .with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"tableId":"%s"}
                    """.formatted(tableId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tableId").value(tableId));

        mvc.perform(get("/api/v1/staff/tables").with(user("barista").roles("STAFF")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("OCCUPIED"));

        mvc.perform(patch("/api/v1/staff/tables/" + tableId + "/status")
                .with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"status":"AVAILABLE"}
                    """))
            .andExpect(status().isConflict());

        CafeOrder stored = orders.findByPublicId(order.getPublicId()).orElseThrow();
        stored.transitionTo(OrderStatus.ACCEPTED);
        stored.transitionTo(OrderStatus.PREPARING);
        stored.transitionTo(OrderStatus.READY);
        stored.transitionTo(OrderStatus.COMPLETED);
        orders.saveAndFlush(stored);

        mvc.perform(patch("/api/v1/staff/tables/" + tableId + "/status")
                .with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"status":"AVAILABLE"}
                    """))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("AVAILABLE"));
    }

    @Test
    void nonDineInOrdersCannotBeAssignedToTables() throws Exception {
        String tableJson = mvc.perform(post("/api/v1/staff/tables").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"label":"Patio","seats":4}
                    """))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String tableId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(tableJson).get("id").asText();
        CafeOrder order = orders.saveAndFlush(new CafeOrder("TAKEAWAY", "Sam", new BigDecimal("4.00")));

        mvc.perform(patch("/api/v1/staff/orders/" + order.getPublicId() + "/table")
                .with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"tableId":"%s"}
                    """.formatted(tableId)))
            .andExpect(status().isConflict());
    }

    @Test
    void reservedTablesRejectDineInOrderAssignment() throws Exception {
        String tableJson = mvc.perform(post("/api/v1/staff/tables").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"label":"Reserved","seats":2}
                    """))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String tableId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(tableJson).get("id").asText();
        mvc.perform(patch("/api/v1/staff/tables/" + tableId + "/status")
                .with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"status":"RESERVED"}
                    """))
            .andExpect(status().isOk());
        CafeOrder order = orders.saveAndFlush(new CafeOrder("DINE_IN", "Taylor", new BigDecimal("5.00")));

        mvc.perform(patch("/api/v1/staff/orders/" + order.getPublicId() + "/table")
                .with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"tableId":"%s"}
                    """.formatted(tableId)))
            .andExpect(status().isConflict());
    }

    private void create(String label, int seats) throws Exception {
        mvc.perform(post("/api/v1/staff/tables").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"" + label + "\",\"seats\":" + seats + "}"))
            .andExpect(status().isCreated());
    }
}
