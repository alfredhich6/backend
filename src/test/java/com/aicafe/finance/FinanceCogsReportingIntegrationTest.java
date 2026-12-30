package com.aicafe.finance;

import com.aicafe.DatabaseTestData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.web.servlet.MvcResult;
import static org.junit.jupiter.api.Assertions.assertEquals;
import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.OrderStatus;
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
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class FinanceCogsReportingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("cogs-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("cogs-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void financeOverviewSeparatesActualCogsByCurrencyAndShowsCostingCoverage() throws Exception {
        CafeOrder eur = completedOrder("EUR costed order", new BigDecimal("12.00"));
        eur.markInventoryCostingPosted(new BigDecimal("2.50"), "EUR");
        orders.saveAndFlush(eur);

        CafeOrder usd = completedOrder("USD costed order", new BigDecimal("15.00"));
        usd.markInventoryCostingPosted(new BigDecimal("3.00"), "USD");
        orders.saveAndFlush(usd);

        CafeOrder partial = completedOrder("Partially costed order", new BigDecimal("9.00"));
        partial.markInventoryCostingPartiallyCosted(new BigDecimal("0.75"), "EUR",
            "Only recipe-tracked stock available at completion was issued.");
        orders.saveAndFlush(partial);

        CafeOrder pending = completedOrder("Pending cost order", new BigDecimal("8.00"));
        pending.markInventoryCostingPending("Insufficient stock at dry store", true);
        orders.saveAndFlush(pending);

        CafeOrder legacy = completedOrder("Legacy order", new BigDecimal("5.00"));
        orders.saveAndFlush(legacy);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String url = "/api/v1/staff/finance/overview?fromDate=" + today + "&toDate=" + today + "&timeZone=UTC";
        MvcResult result = mvc.perform(get(url).with(user("cogs-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.cogsPostedOrderCount").value(2))
            .andExpect(jsonPath("$.cogsPartiallyCostedOrderCount").value(1))
            .andExpect(jsonPath("$.cogsPendingOrderCount").value(1))
            .andExpect(jsonPath("$.cogsNotAssessedOrderCount").value(1))
            .andExpect(jsonPath("$.cogsTotalsByCurrency.length()").value(2))
            .andExpect(jsonPath("$.cogsTotalsByCurrency[0].currency").value("EUR"))
            .andExpect(jsonPath("$.cogsTotalsByCurrency[0].amount").value(3.25))
            .andExpect(jsonPath("$.cogsTotalsByCurrency[0].orderCount").value(2))
            .andExpect(jsonPath("$.cogsTotalsByCurrency[1].currency").value("USD"))
            .andExpect(jsonPath("$.cogsTotalsByCurrency[1].amount").value(3.00))
            .andExpect(jsonPath("$.dailyCogs.length()").value(2))
            .andReturn();
        JsonNode rows = mapper.readTree(result.getResponse().getContentAsString()).path("orders");
        long pendingRows = count(rows, "PENDING");
        long postedRows = count(rows, "POSTED");
        long partialRows = count(rows, "PARTIALLY_COSTED");
        assertEquals(1L, pendingRows);
        assertEquals(2L, postedRows);
        assertEquals(1L, partialRows);
    }

    @Test
    void staffCannotReadManagerFinanceCogsReport() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        mvc.perform(get("/api/v1/staff/finance/overview")
                .param("fromDate", today.toString()).param("toDate", today.toString()).param("timeZone", "UTC")
                .with(user("cogs-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
    }

    private long count(JsonNode rows, String status) {
        long count = 0;
        for (JsonNode row : rows) if (status.equals(row.path("inventoryCostingStatus").asText())) count++;
        return count;
    }

    private CafeOrder completedOrder(String name, BigDecimal total) {
        CafeOrder order = new CafeOrder("TAKEAWAY", name, total);
        order.transitionTo(OrderStatus.ACCEPTED);
        order.transitionTo(OrderStatus.PREPARING);
        order.transitionTo(OrderStatus.READY);
        order.complete(null, null, false);
        return order;
    }
}
