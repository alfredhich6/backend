package com.aicafe.orders;

import com.aicafe.DatabaseTestData;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.tables.CafeTable;
import com.aicafe.tables.CafeTableRepository;
import com.aicafe.tables.CafeTableStatus;
import com.aicafe.menu.MenuCategory;
import com.aicafe.menu.MenuCategoryRepository;
import com.aicafe.menu.MenuItem;
import com.aicafe.menu.MenuItemRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
class OrderWorkflowIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired CafeTableRepository tables;
    @Autowired MenuCategoryRepository categories;
    @Autowired MenuItemRepository menuItems;

    @BeforeEach
    void clean() {
        DatabaseTestData.clear(jdbc);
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
    @Transactional
    void publicAndStaffOrderPlacementCapturesTheMenuCategorySnapshot() throws Exception {
        MenuCategory category = categories.saveAndFlush(new MenuCategory("Beverages", 1, true));
        MenuItem menuItem = menuItems.saveAndFlush(
            new MenuItem(category, "Latte", "Milk coffee", new BigDecimal("4.50"), true));

        mvc.perform(post("/api/v1/orders").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderType\":\"TAKEAWAY\",\"customerName\":\"Guest\",\"items\":[{\"menuItemId\":\"" + menuItem.getId() + "\",\"quantity\":1}]}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.items[0].name").value("Latte"))
            .andExpect(jsonPath("$.salesCurrency").value("EUR"));

        CafeOrder saved = orders.findAllByOrderByCreatedAtAsc().get(0);
        org.assertj.core.api.Assertions.assertThat(saved.getSalesCurrency()).isEqualTo("EUR");
        CafeOrderItem savedLine = saved.getItems().get(0);
        org.assertj.core.api.Assertions.assertThat(savedLine.getCategoryId()).isEqualTo(category.getId());
        org.assertj.core.api.Assertions.assertThat(savedLine.getCategoryName()).isEqualTo("Beverages");
    }

    @Test
    void staffCanAdvanceOrderOnlyThroughAllowedTransitions() throws Exception {
        CafeOrder order = createOrder("Cappuccino");
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/status";

        update(path, "ACCEPTED").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.updatedAt").isNotEmpty());
        update(path, "PREPARING").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PREPARING"));
        update(path, "READY").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("READY"));
        update(path, "COMPLETED").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"));

        mvc.perform(get("/api/v1/orders/" + order.getPublicId()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.updatedAt").isNotEmpty());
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
    void cancellingDineInOrderAutomaticallyReleasesItsTable() throws Exception {
        CafeTable table = tables.saveAndFlush(new CafeTable("Window 1", 2));
        CafeOrder order = createDineInOrder(table);
        table.updateStatus(CafeTableStatus.OCCUPIED);
        tables.saveAndFlush(table);

        update("/api/v1/staff/orders/" + order.getPublicId() + "/status", "CANCELLED")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));

        org.assertj.core.api.Assertions.assertThat(
            tables.findById(table.getId()).orElseThrow().getStatus())
            .isEqualTo(CafeTableStatus.AVAILABLE);
    }

    @Test
    void completingDineInOrderAutomaticallyReleasesItsTable() throws Exception {
        CafeTable table = tables.saveAndFlush(new CafeTable("Patio 1", 4));
        CafeOrder order = createDineInOrder(table);
        table.updateStatus(CafeTableStatus.OCCUPIED);
        tables.saveAndFlush(table);

        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/status";
        update(path, "ACCEPTED").andExpect(status().isOk());
        update(path, "PREPARING").andExpect(status().isOk());
        update(path, "READY").andExpect(status().isOk());
        update(path, "COMPLETED").andExpect(status().isOk());

        org.assertj.core.api.Assertions.assertThat(
            tables.findById(table.getId()).orElseThrow().getStatus())
            .isEqualTo(CafeTableStatus.AVAILABLE);
    }

    @Test
    void terminalOrderDoesNotReleaseTableWhileAnotherActiveOrderUsesIt() throws Exception {
        CafeTable table = tables.saveAndFlush(new CafeTable("Shared Table", 4));
        CafeOrder first = createDineInOrder(table);
        CafeOrder second = createDineInOrder(table);
        table.updateStatus(CafeTableStatus.OCCUPIED);
        tables.saveAndFlush(table);

        update("/api/v1/staff/orders/" + first.getPublicId() + "/status", "CANCELLED")
            .andExpect(status().isOk());

        org.assertj.core.api.Assertions.assertThat(
            tables.findById(table.getId()).orElseThrow().getStatus())
            .isEqualTo(CafeTableStatus.OCCUPIED);
        org.assertj.core.api.Assertions.assertThat(
            orders.findByPublicId(second.getPublicId()).orElseThrow().getStatus())
            .isEqualTo("RECEIVED");
    }

    private CafeOrder createDineInOrder(CafeTable table) {
        CafeOrder order = new CafeOrder("DINE_IN", "Guest", new BigDecimal("8.50"));
        order.assignToTable(table.getId());
        order.addItem(new CafeOrderItem(UUID.randomUUID(), "Latte", 1, new BigDecimal("8.50")));
        return orders.saveAndFlush(order);
    }


    @Test
    void staffCanCompleteOrderAndRecordFullPaymentInTheSameAction() throws Exception {
        CafeOrder order = createOrder("Flat white");
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/status";
        update(path, "ACCEPTED").andExpect(status().isOk());
        update(path, "PREPARING").andExpect(status().isOk());
        update(path, "READY").andExpect(status().isOk());

        completeWithPayment(path, true, "CASH", "4.50")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.paymentStatus").value("PAID"))
            .andExpect(jsonPath("$.paymentMethod").value("CASH"))
            .andExpect(jsonPath("$.paidAmount").value(4.50))
            .andExpect(jsonPath("$.paidAt").isNotEmpty());

        mvc.perform(get("/api/v1/orders/" + order.getPublicId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.paymentStatus").value("PAID"))
            .andExpect(jsonPath("$.paymentMethod").value("CASH"));
    }

    @Test
    void staffCanCompleteAnUnpaidOrderAndItRemainsOutstanding() throws Exception {
        CafeOrder order = createOrder("Americano");
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/status";
        update(path, "ACCEPTED").andExpect(status().isOk());
        update(path, "PREPARING").andExpect(status().isOk());
        update(path, "READY").andExpect(status().isOk());
        completeWithPayment(path, false, null, null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.paymentStatus").value("UNPAID"))
            .andExpect(jsonPath("$.paymentMethod").value((Object) null))
            .andExpect(jsonPath("$.inventoryCostingStatus").value("NOT_ASSESSED"))
            .andExpect(jsonPath("$.inventoryCostingNote")
                .value("Ingredient inventory tracking is not configured for the sold menu items; no stock was deducted."));

        String today = LocalDate.now(ZoneOffset.UTC).toString();
        mvc.perform(get("/api/v1/staff/finance/overview")
                .param("fromDate", today).param("toDate", today).param("timeZone", "UTC")
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedOrderCount").value(1))
            .andExpect(jsonPath("$.grossSales").value(4.50))
            .andExpect(jsonPath("$.unpaidBalance").value(4.50))
            .andExpect(jsonPath("$.cogsNotAssessedOrderCount").value(1));
    }

    @Test
    void completingOrderRequiresExplicitPaidOrUnpaidConfirmation() throws Exception {
        CafeOrder order = createOrder("Mocha");
        mvc.perform(patch("/api/v1/staff/orders/" + order.getPublicId() + "/status")
                .with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\"}"))
            .andExpect(status().isConflict());

        org.assertj.core.api.Assertions.assertThat(
            orders.findByPublicId(order.getPublicId()).orElseThrow().getStatus())
            .isEqualTo("RECEIVED");
    }

    @Test
    void paymentAmountMustMatchTheFullOrderTotalInThisInitialTenderVersion() throws Exception {
        CafeOrder order = createOrder("Tea");
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/status";
        update(path, "ACCEPTED").andExpect(status().isOk());
        update(path, "PREPARING").andExpect(status().isOk());
        update(path, "READY").andExpect(status().isOk());

        completeWithPayment(path, true, "CARD", "3.00")
            .andExpect(status().isConflict());

        org.assertj.core.api.Assertions.assertThat(
            orders.findByPublicId(order.getPublicId()).orElseThrow().getStatus())
            .isEqualTo("READY");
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
        String body = "COMPLETED".equals(status)
            ? "{\"status\":\"COMPLETED\",\"payment\":{\"paid\":false}}"
            : "{\"status\":\"" + status + "\"}";
        return mvc.perform(patch(path).with(user("barista").roles("STAFF")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private org.springframework.test.web.servlet.ResultActions completeWithPayment(
            String path, boolean paid, String method, String amount) throws Exception {
        String payment = paid
            ? "{\"paid\":true,\"method\":\"" + method + "\",\"amount\":" + amount + "}"
            : "{\"paid\":false}";
        return mvc.perform(patch(path).with(user("barista").roles("STAFF")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\":\"COMPLETED\",\"payment\":" + payment + "}"));
    }
}
