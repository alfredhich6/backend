package com.aicafe.system;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderItem;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.aicafe.tables.CafeTable;
import com.aicafe.tables.CafeTableRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class DashboardIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv().getOrDefault("TEST_DATABASE_URL",
            "jdbc:postgresql://localhost:5432/aicafe_test"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "cafe_test"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "cafe_test"));
    }

    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired CafeTableRepository tables;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE TABLE cafe_order_items, cafe_orders, cafe_tables, staff_users CASCADE");
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("barista", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void dashboardRequiresAnActiveStaffSession() throws Exception {
        mvc.perform(get("/api/v1/staff/dashboard")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/staff/dashboard").with(user("barista").roles("STAFF")))
            .andExpect(status().isOk());
        StaffUser staff = users.findByUsernameIgnoreCase("barista").orElseThrow();
        staff.setActive(false);
        users.saveAndFlush(staff);
        mvc.perform(get("/api/v1/staff/dashboard").with(user("barista").roles("STAFF")))
            .andExpect(status().isForbidden());
    }

    @Test
    void dashboardAggregatesOrdersAndTableCapacityFromPersistedRecords() throws Exception {
        CafeOrder completed = order("COMPLETED", "3.50");
        order("RECEIVED", "5.00");
        tables.saveAndFlush(new CafeTable("Patio 1", 4));
        CafeTable occupied = tables.saveAndFlush(new CafeTable("Window 2", 2));
        occupied.updateStatus(com.aicafe.tables.CafeTableStatus.OCCUPIED);
        tables.saveAndFlush(occupied);

        mvc.perform(get("/api/v1/staff/dashboard").with(user("barista").roles("STAFF")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ordersToday").value(2))
            .andExpect(jsonPath("$.completedSalesToday").value(3.50))
            .andExpect(jsonPath("$.activeOrders").value(1))
            .andExpect(jsonPath("$.ordersByStatus.COMPLETED").value(1))
            .andExpect(jsonPath("$.ordersByStatus.RECEIVED").value(1))
            .andExpect(jsonPath("$.tablesByStatus.AVAILABLE").value(1))
            .andExpect(jsonPath("$.tablesByStatus.OCCUPIED").value(1))
            .andExpect(jsonPath("$.totalSeats").value(6))
            .andExpect(jsonPath("$.occupiedSeats").value(2))
            .andExpect(jsonPath("$.recentOrders.length()").value(2))
            .andExpect(jsonPath("$.recentOrders[0].id").value(completed.getPublicId().toString()));
    }

    private CafeOrder order(String status, String total) {
        CafeOrder order = new CafeOrder("TAKEAWAY", "Guest", new BigDecimal(total));
        if ("COMPLETED".equals(status)) {
            order.transitionTo(com.aicafe.orders.OrderStatus.ACCEPTED);
            order.transitionTo(com.aicafe.orders.OrderStatus.PREPARING);
            order.transitionTo(com.aicafe.orders.OrderStatus.READY);
            order.transitionTo(com.aicafe.orders.OrderStatus.COMPLETED);
        }
        order.addItem(new CafeOrderItem(UUID.randomUUID(), "Coffee", 1, new BigDecimal(total)));
        return orders.saveAndFlush(order);
    }
}
