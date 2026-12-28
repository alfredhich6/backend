package com.aicafe.orders;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import java.math.BigDecimal;
import java.util.UUID;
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
class OrderWorkflowIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv().getOrDefault("TEST_DATABASE_URL",
            "jdbc:postgresql://localhost:5432/aicafe_test"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "cafe_test"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "cafe_test"));
    }

    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE TABLE cafe_order_items, cafe_orders, staff_users CASCADE");
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("barista", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void anonymousCannotReadStaffOrderQueue() throws Exception {
        mvc.perform(get("/api/v1/staff/orders")).andExpect(status().isUnauthorized());
    }

    @Test
    void staffCanReadQueueAndFilterByStatus() throws Exception {
        CafeOrder received = createOrder("Latte");
        createOrder("Tea");

        mvc.perform(get("/api/v1/staff/orders").with(user("barista").roles("STAFF")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].status").value("RECEIVED"))
            .andExpect(jsonPath("$[0].items[0].name").value("Latte"));

        mvc.perform(get("/api/v1/staff/orders").param("status", "RECEIVED")
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));

        mvc.perform(get("/api/v1/staff/orders").param("status", "READY")
                .with(user("barista").roles("STAFF")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void staffCanAdvanceOrderOnlyThroughAllowedTransitions() throws Exception {
        CafeOrder order = createOrder("Cappuccino");
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/status";

        update(path, "ACCEPTED").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACCEPTED"))\n            .andExpect(jsonPath("$.updatedAt").isNotEmpty());
        update(path, "PREPARING").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PREPARING"));
        update(path, "READY").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("READY"));
        update(path, "COMPLETED").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"));

        mvc.perform(get("/api/v1/orders/" + order.getPublicId()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))\n            .andExpect(jsonPath("$.updatedAt").isNotEmpty());
    }

    @Test
    void invalidTransitionIsConflictAndReceivedOrderCanBeCancelled() throws Exception {
        CafeOrder order = createOrder("Espresso");
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/status";

        update(path, "READY").andExpect(status().isConflict());
        update(path, "CANCELLED").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));
        update(path, "ACCEPTED").andExpect(status().isConflict());
    }

    @Test
    void inactiveStaffSessionLosesOrderQueueAccess() throws Exception {
        StaffUser staff = users.findByUsernameIgnoreCase("barista").orElseThrow();
        staff.setActive(false);
        users.saveAndFlush(staff);

        mvc.perform(get("/api/v1/staff/orders").with(user("barista").roles("STAFF")))
            .andExpect(status().isForbidden());
    }

    private CafeOrder createOrder(String itemName) {
        CafeOrder order = new CafeOrder("TAKEAWAY", "Guest", new BigDecimal("4.50"));
        order.addItem(new CafeOrderItem(UUID.randomUUID(), itemName, 1, new BigDecimal("4.50")));
        return orders.saveAndFlush(order);
    }

    private org.springframework.test.web.servlet.ResultActions update(String path, String status) throws Exception {
        return mvc.perform(patch(path).with(user("barista").roles("STAFF")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + status + "\"}"));
    }
}
