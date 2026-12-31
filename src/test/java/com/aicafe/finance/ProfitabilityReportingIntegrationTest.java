package com.aicafe.finance;

import com.aicafe.DatabaseTestData;
import com.aicafe.inventory.InventoryCostingSettingsRepository;
import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.OrderRefund;
import com.aicafe.orders.OrderRefundRepository;
import com.aicafe.orders.OrderStatus;
import com.aicafe.orders.PaymentMethod;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ProfitabilityReportingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired OrderRefundRepository refunds;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("profit-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("profit-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void reportsNetSalesAfterRefundsAndIngredientContributionOnlyWithCompleteMatchingCosts() throws Exception {
        CafeOrder order = new CafeOrder("TAKEAWAY", "Profit order", new BigDecimal("100.00"));
        order.configureTax(true, "VAT", new BigDecimal("10.0000"), "EXCLUSIVE");
        order.transitionTo(OrderStatus.ACCEPTED);
        order.transitionTo(OrderStatus.PREPARING);
        order.transitionTo(OrderStatus.READY);
        order.complete(PaymentMethod.CASH, new BigDecimal("110.00"), true);
        order.markInventoryCostingPosted(new BigDecimal("20.000000000"), "EUR");
        orders.saveAndFlush(order);
        refunds.saveAndFlush(new OrderRefund(order, UUID.randomUUID(), "test-fingerprint",
            new BigDecimal("11.00"), new BigDecimal("1.00"), BigDecimal.ZERO,
            "CASH", "Partial customer refund", "profit-manager"));

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        mvc.perform(get("/api/v1/staff/finance/profitability")
                .param("fromDate", today.toString()).param("toDate", today.toString()).param("timeZone", "UTC")
                .with(user("profit-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies.length()").value(1))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].netSalesBeforeRefunds").value(100.00))
            .andExpect(jsonPath("$.currencies[0].refundedSales").value(10.00))
            .andExpect(jsonPath("$.currencies[0].netSalesAfterRefunds").value(90.00))
            .andExpect(jsonPath("$.currencies[0].fullyCostedOrderCount").value(1))
            .andExpect(jsonPath("$.currencies[0].fullyCostedOrderCoveragePercent").value(100.00))
            .andExpect(jsonPath("$.currencies[0].ingredientContribution").value(70.00))
            .andExpect(jsonPath("$.currencies[0].status").value("READY"));
    }

    @Test
    void doesNotCalculateContributionForUnassessedTaxOrIncompleteCogs() throws Exception {
        CafeOrder order = completedOrder("Unassessed tax", new BigDecimal("50.00"));
        order.markInventoryCostingPosted(new BigDecimal("5.000000000"), "EUR");
        orders.saveAndFlush(order);

        CafeOrder partial = new CafeOrder("TAKEAWAY", "Partial COGS", new BigDecimal("30.00"));
        partial.configureTax(true, "VAT", BigDecimal.ZERO, "EXCLUSIVE");
        partial.transitionTo(OrderStatus.ACCEPTED);
        partial.transitionTo(OrderStatus.PREPARING);
        partial.transitionTo(OrderStatus.READY);
        partial.complete(null, null, false);
        partial.markInventoryCostingPartiallyCosted(new BigDecimal("2.000000000"), "EUR", "Some recipe lines remain unvalued.");
        orders.saveAndFlush(partial);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        mvc.perform(get("/api/v1/staff/finance/profitability")
                .param("fromDate", today.toString()).param("toDate", today.toString()).param("timeZone", "UTC")
                .with(user("profit-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies[0].ingredientContribution").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.currencies[0].status").value("TAX_NOT_ASSESSED"))
            .andExpect(jsonPath("$.currencies[0].taxNotAssessedOrderCount").value(1))
            .andExpect(jsonPath("$.currencies[0].partiallyCostedOrderCount").value(1));
    }

    @Test
    void doesNotSubtractCogsAcrossDifferentCurrencies() throws Exception {
        CafeOrder order = new CafeOrder("TAKEAWAY", "Currency mismatch", new BigDecimal("20.00"));
        order.configureTax(true, "VAT", BigDecimal.ZERO, "EXCLUSIVE");
        order.transitionTo(OrderStatus.ACCEPTED);
        order.transitionTo(OrderStatus.PREPARING);
        order.transitionTo(OrderStatus.READY);
        order.complete(null, null, false);
        order.markInventoryCostingPosted(new BigDecimal("3.000000000"), "USD");
        orders.saveAndFlush(order);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        mvc.perform(get("/api/v1/staff/finance/profitability")
                .param("fromDate", today.toString()).param("toDate", today.toString()).param("timeZone", "UTC")
                .with(user("profit-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies[0].ingredientContribution").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.currencies[0].status").value("COGS_CURRENCY_MISMATCH"))
            .andExpect(jsonPath("$.currencies[0].cogsCurrencyMismatchOrderCount").value(1))
            .andExpect(jsonPath("$.currencies[0].recordedCogsByCurrency[0].currency").value("USD"));
    }

    @Test
    void staffCannotReadManagerProfitabilityReport() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        mvc.perform(get("/api/v1/staff/finance/profitability")
                .param("fromDate", today.toString()).param("toDate", today.toString()).param("timeZone", "UTC")
                .with(user("profit-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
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
