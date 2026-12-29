package com.aicafe.finance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderItem;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.OrderStatus;
import com.aicafe.orders.PaymentMethod;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class SalesMenuAnalyticsIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    private final ZoneId zone = ZoneId.of("Europe/Berlin");
    private LocalDate businessDate;
    private UUID drinksId;
    private UUID bakeryId;
    private UUID latteId;

    @BeforeEach
    void clean() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("barista", encoder.encode("another-strong-password"), StaffRole.STAFF));
        businessDate = Instant.now().atZone(zone).toLocalDate();
        drinksId = UUID.randomUUID();
        bakeryId = UUID.randomUUID();
        latteId = UUID.randomUUID();
    }

    @Test
    void reportsItemCategoryAndChannelSalesUsingHistoricalOrderLineSnapshots() throws Exception {
        completed("TAKEAWAY", "11.00", true,
            new CafeOrderItem(latteId, "Latte", drinksId, "Drinks", 2, new BigDecimal("4.00")),
            new CafeOrderItem(UUID.randomUUID(), "Muffin", bakeryId, "Bakery", 1, new BigDecimal("3.00")));
        completed("TAKEAWAY", "4.00", true,
            new CafeOrderItem(latteId, "Latte", drinksId, "Drinks", 1, new BigDecimal("4.00")));
        completed("DINE_IN", "2.00", false,
            new CafeOrderItem(UUID.randomUUID(), "Cookie", 1, new BigDecimal("2.00")));

        mvc.perform(get("/api/v1/staff/finance/sales-analysis")
                .param("fromDate", businessDate.toString())
                .param("toDate", businessDate.toString())
                .param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedOrderCount").value(3))
            .andExpect(jsonPath("$.grossSales").value(17.00))
            .andExpect(jsonPath("$.unitsSold").value(5))
            .andExpect(jsonPath("$.categories.length()").value(3))
            .andExpect(jsonPath("$.categories[0].categoryName").value("Drinks"))
            .andExpect(jsonPath("$.categories[0].orderCount").value(2))
            .andExpect(jsonPath("$.categories[0].quantitySold").value(3))
            .andExpect(jsonPath("$.categories[0].grossSales").value(12.00))
            .andExpect(jsonPath("$.categories[2].categoryName").value("Unattributed (legacy orders)"))
            .andExpect(jsonPath("$.items[0].itemName").value("Latte"))
            .andExpect(jsonPath("$.items[0].quantitySold").value(3))
            .andExpect(jsonPath("$.items[0].grossSales").value(12.00))
            .andExpect(jsonPath("$.channels[0].orderType").value("TAKEAWAY"))
            .andExpect(jsonPath("$.channels[0].orderCount").value(2))
            .andExpect(jsonPath("$.channels[0].grossSales").value(15.00));
    }

    @Test
    void salesAnalysisIsManagerOnlyAndValidatesDateAndTimeZone() throws Exception {
        var request = get("/api/v1/staff/finance/sales-analysis")
            .param("fromDate", businessDate.toString())
            .param("toDate", businessDate.toString())
            .param("timeZone", zone.getId());
        mvc.perform(request).andExpect(status().isUnauthorized());
        mvc.perform(request.with(user("barista").roles("STAFF"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff/finance/sales-analysis")
                .param("fromDate", businessDate.toString())
                .param("toDate", businessDate.minusDays(1).toString())
                .param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/staff/finance/sales-analysis")
                .param("fromDate", businessDate.toString())
                .param("toDate", businessDate.toString())
                .param("timeZone", "Not/A_Zone")
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isBadRequest());
    }

    private CafeOrder completed(String type, String total, boolean paid, CafeOrderItem... lines) {
        BigDecimal amount = new BigDecimal(total);
        CafeOrder order = new CafeOrder(type, null, amount);
        for (CafeOrderItem line : lines) order.addItem(line);
        order.transitionTo(OrderStatus.ACCEPTED);
        order.transitionTo(OrderStatus.PREPARING);
        order.transitionTo(OrderStatus.READY);
        order.complete(paid ? PaymentMethod.CASH : null, paid ? amount : null, paid);
        return orders.saveAndFlush(order);
    }
}
