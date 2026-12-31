package com.aicafe.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.nullValue;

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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class DailySalesCloseoutIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    private final ZoneId zone = ZoneId.of("Europe/Berlin");
    private LocalDate businessDate;

    @BeforeEach
    void clean() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("barista", encoder.encode("another-strong-password"), StaffRole.STAFF));
        businessDate = Instant.now().atZone(zone).toLocalDate();
    }

    @Test
    void financeEndpointsAreManagerOnly() throws Exception {
        String summary = "/api/v1/staff/finance/daily-summary";
        mvc.perform(get(summary).param("businessDate", businessDate.toString()).param("timeZone", zone.getId()))
            .andExpect(status().isUnauthorized());
        mvc.perform(get(summary).param("businessDate", businessDate.toString()).param("timeZone", zone.getId())
                .with(user("barista").roles("STAFF")))
            .andExpect(status().isForbidden());
        mvc.perform(get(summary).param("businessDate", businessDate.toString()).param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.closeoutStatus").value("NOT_OPEN"))
            .andExpect(jsonPath("$.openingCash").value(nullValue()))
            .andExpect(jsonPath("$.expectedCash").value(nullValue()));
    }

    @Test
    void dailySummarySeparatesSalesTendersAndUnpaidOrders() throws Exception {
        completed("Cash order", "10.00", PaymentMethod.CASH, true);
        completed("Card order", "5.00", PaymentMethod.CARD, true);
        completed("Other order", "3.00", PaymentMethod.OTHER, true);
        completed("Unpaid order", "7.00", null, false);
        cancelled("Cancelled order", "8.00");

        mvc.perform(get("/api/v1/staff/finance/daily-summary")
                .param("businessDate", businessDate.toString()).param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedOrderCount").value(4))
            .andExpect(jsonPath("$.paidOrderCount").value(3))
            .andExpect(jsonPath("$.unpaidOrderCount").value(1))
            .andExpect(jsonPath("$.grossSales").value(25.00))
            .andExpect(jsonPath("$.cashCollected").value(10.00))
            .andExpect(jsonPath("$.cardCollected").value(5.00))
            .andExpect(jsonPath("$.otherCollected").value(3.00))
            .andExpect(jsonPath("$.unpaidBalance").value(7.00));
    }

    @Test
    void closeoutLocksReconciledSnapshotAndRequiresReasonForVariance() throws Exception {
        completed("Cash", "10.00", PaymentMethod.CASH, true);
        completed("External card", "5.00", PaymentMethod.CARD, true);
        completed("Unpaid", "7.00", null, false);
        String openBody = mapper.writeValueAsString(new OpenRequest(businessDate, zone.getId(), new BigDecimal("50.00")));
        MvcResult opened = mvc.perform(post("/api/v1/staff/finance/closeouts/open")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(openBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.closeoutStatus").value("OPEN"))
            .andExpect(jsonPath("$.openingCash").value(50.00))
            .andExpect(jsonPath("$.expectedCash").value(60.00))
            .andReturn();
        String id = mapper.readTree(opened.getResponse().getContentAsString()).get("closeoutId").asText();

        mvc.perform(post("/api/v1/staff/finance/closeouts/" + id + "/close")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"countedCash\":59.00,\"externalCardBatchTotal\":5.50}"))
            .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/staff/finance/closeouts/" + id + "/close")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"countedCash\":59.00,\"externalCardBatchTotal\":5.50,\"varianceReason\":\"Cash short by one; terminal batch includes a manual correction\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.closeoutStatus").value("CLOSED"))
            .andExpect(jsonPath("$.completedOrderCount").value(3))
            .andExpect(jsonPath("$.grossSales").value(22.00))
            .andExpect(jsonPath("$.unpaidBalance").value(7.00))
            .andExpect(jsonPath("$.expectedCash").value(60.00))
            .andExpect(jsonPath("$.cashVariance").value(-1.00))
            .andExpect(jsonPath("$.cardVariance").value(0.50));

        mvc.perform(get("/api/v1/staff/finance/daily-summary")
                .param("businessDate", businessDate.toString()).param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.closeoutStatus").value("CLOSED"))
            .andExpect(jsonPath("$.cashVariance").value(-1.00));

        mvc.perform(post("/api/v1/staff/finance/closeouts/open")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(openBody))
            .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/staff/finance/closeouts/" + id + "/close")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"countedCash\":60.00,\"externalCardBatchTotal\":5.00}"))
            .andExpect(status().isConflict());
    }

    @Test
    void closedSnapshotFlagsLaterSameDayActivityWithoutChangingLockedTotals() throws Exception {
        completed("Original sale", "10.00", PaymentMethod.CASH, true);
        String openBody = mapper.writeValueAsString(new OpenRequest(businessDate, zone.getId(), new BigDecimal("0.00")));
        MvcResult opened = mvc.perform(post("/api/v1/staff/finance/closeouts/open")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(openBody))
            .andExpect(status().isCreated()).andReturn();
        String id = mapper.readTree(opened.getResponse().getContentAsString()).get("closeoutId").asText();
        mvc.perform(post("/api/v1/staff/finance/closeouts/" + id + "/close")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"countedCash\":10.00,\"externalCardBatchTotal\":0.00}"))
            .andExpect(status().isOk());

        completed("Late sale", "3.00", PaymentMethod.CASH, true);
        mvc.perform(get("/api/v1/staff/finance/daily-summary")
                .param("businessDate", businessDate.toString()).param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.closeoutStatus").value("CLOSED"))
            .andExpect(jsonPath("$.grossSales").value(10.00))
            .andExpect(jsonPath("$.activityAfterCloseout").value(true));
    }

    @Test
    void closeoutNetTendersIncludeRefundsAndExcludeCompedOrdersFromUnpaidBalance() throws Exception {
        CafeOrder paid = completed("Cash sale", "10.00", PaymentMethod.CASH, true);
        mvc.perform(post("/api/v1/staff/orders/" + paid.getPublicId() + "/refunds")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestKey\":\"closeout-refund-1\",\"amount\":2.00,\"method\":\"CASH\",\"reason\":\"Cash refund\"}"))
            .andExpect(status().isCreated());

        CafeOrder comped = new CafeOrder("TAKEAWAY", null, new BigDecimal("5.00"));
        comped.addItem(new CafeOrderItem(UUID.randomUUID(), "Complimentary item", 1, new BigDecimal("5.00")));
        comped.applyDiscount(com.aicafe.orders.DiscountType.PERCENTAGE, new BigDecimal("100"),
            "Manager approved comp", "owner");
        comped.transitionTo(OrderStatus.ACCEPTED);
        comped.transitionTo(OrderStatus.PREPARING);
        comped.transitionTo(OrderStatus.READY);
        comped.complete(null, null, false);
        orders.saveAndFlush(comped);

        mvc.perform(get("/api/v1/staff/finance/daily-summary")
                .param("businessDate", businessDate.toString()).param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedOrderCount").value(2))
            .andExpect(jsonPath("$.paidOrderCount").value(1))
            .andExpect(jsonPath("$.unpaidOrderCount").value(0))
            .andExpect(jsonPath("$.compedOrderCount").value(1))
            .andExpect(jsonPath("$.grossSales").value(15.00))
            .andExpect(jsonPath("$.discountTotal").value(5.00))
            .andExpect(jsonPath("$.refundTotal").value(2.00))
            .andExpect(jsonPath("$.cashCollected").value(8.00))
            .andExpect(jsonPath("$.unpaidBalance").value(0.00));

        MvcResult opened = mvc.perform(post("/api/v1/staff/finance/closeouts/open")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(new OpenRequest(businessDate, zone.getId(), new BigDecimal("20.00")))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.expectedCash").value(28.00))
            .andReturn();
        String id = mapper.readTree(opened.getResponse().getContentAsString()).get("closeoutId").asText();

        mvc.perform(post("/api/v1/staff/finance/closeouts/" + id + "/close")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"countedCash\":28.00,\"externalCardBatchTotal\":0.00}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.compedOrderCount").value(1))
            .andExpect(jsonPath("$.discountTotal").value(5.00))
            .andExpect(jsonPath("$.refundTotal").value(2.00));
    }

    @Test
    void daylightSavingBusinessDayUsesLocalMidnightBoundaries() throws Exception {
        LocalDate springForward = LocalDate.of(2026, 3, 29);
        mvc.perform(get("/api/v1/staff/finance/daily-summary")
                .param("businessDate", springForward.toString()).param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.periodStart").value("2026-03-28T23:00:00Z"))
            .andExpect(jsonPath("$.periodEnd").value("2026-03-29T22:00:00Z"));
    }

    @Test
    void invalidTimeZoneIsRejected() throws Exception {
        mvc.perform(get("/api/v1/staff/finance/daily-summary")
                .param("businessDate", businessDate.toString()).param("timeZone", "Not/A_Zone")
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isBadRequest());
    }


    @Test
    void financeOverviewAggregatesDailySeriesAndProvidesSourceOrderRows() throws Exception {
        completed("Cash", "10.00", PaymentMethod.CASH, true);
        completed("External card", "5.00", PaymentMethod.CARD, true);
        completed("Unpaid", "7.00", null, false);
        cancelled("Cancelled", "8.00");

        mvc.perform(get("/api/v1/staff/finance/overview")
                .param("fromDate", businessDate.toString())
                .param("toDate", businessDate.toString())
                .param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedOrderCount").value(3))
            .andExpect(jsonPath("$.paidOrderCount").value(2))
            .andExpect(jsonPath("$.unpaidOrderCount").value(1))
            .andExpect(jsonPath("$.grossSales").value(22.00))
            .andExpect(jsonPath("$.cashCollected").value(10.00))
            .andExpect(jsonPath("$.cardCollected").value(5.00))
            .andExpect(jsonPath("$.otherCollected").value(0.00))
            .andExpect(jsonPath("$.unpaidBalance").value(7.00))
            .andExpect(jsonPath("$.daily.length()").value(1))
            .andExpect(jsonPath("$.daily[0].businessDate").value(businessDate.toString()))
            .andExpect(jsonPath("$.daily[0].grossSales").value(22.00))
            .andExpect(jsonPath("$.orders.length()").value(3))
            .andExpect(jsonPath("$.orders[*].unpaidBalance").value(org.hamcrest.Matchers.hasItem(7)));
    }

    @Test
    void financeOverviewSeparatesSubtotalsDiscountsRefundsAndCompedOrders() throws Exception {
        CafeOrder paid = completed("Cash sale", "10.00", PaymentMethod.CASH, true);
        mvc.perform(post("/api/v1/staff/orders/" + paid.getPublicId() + "/refunds")
                .with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestKey\":\"overview-refund-1\",\"amount\":2.00,\"method\":\"CASH\",\"reason\":\"Refund recorded\"}"))
            .andExpect(status().isCreated());

        CafeOrder comped = new CafeOrder("TAKEAWAY", null, new BigDecimal("5.00"));
        comped.addItem(new CafeOrderItem(UUID.randomUUID(), "Complimentary item", 1, new BigDecimal("5.00")));
        comped.applyDiscount(com.aicafe.orders.DiscountType.PERCENTAGE, new BigDecimal("100"),
            "Manager approved comp", "owner");
        comped.transitionTo(OrderStatus.ACCEPTED);
        comped.transitionTo(OrderStatus.PREPARING);
        comped.transitionTo(OrderStatus.READY);
        comped.complete(null, null, false);
        orders.saveAndFlush(comped);

        mvc.perform(get("/api/v1/staff/finance/overview")
                .param("fromDate", businessDate.toString())
                .param("toDate", businessDate.toString())
                .param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedOrderCount").value(2))
            .andExpect(jsonPath("$.paidOrderCount").value(1))
            .andExpect(jsonPath("$.unpaidOrderCount").value(0))
            .andExpect(jsonPath("$.compedOrderCount").value(1))
            .andExpect(jsonPath("$.grossSales").value(15.00))
            .andExpect(jsonPath("$.discountTotal").value(5.00))
            .andExpect(jsonPath("$.netSalesAfterDiscounts").value(10.00))
            .andExpect(jsonPath("$.refundTotal").value(2.00))
            .andExpect(jsonPath("$.netSalesAfterRefunds").value(8.00))
            .andExpect(jsonPath("$.cashCollected").value(8.00))
            .andExpect(jsonPath("$.refunds.length()").value(1))
            .andExpect(jsonPath("$.daily[0].discounts").value(5.00))
            .andExpect(jsonPath("$.daily[0].refunds").value(2.00))
            .andExpect(jsonPath("$.daily[0].netSalesAfterRefunds").value(8.00));
    }

    @Test
    void financeOverviewIsManagerOnlyAndRejectsInvalidRanges() throws Exception {
        var request = get("/api/v1/staff/finance/overview")
            .param("fromDate", businessDate.toString())
            .param("toDate", businessDate.toString())
            .param("timeZone", zone.getId());
        mvc.perform(request).andExpect(status().isUnauthorized());
        mvc.perform(request.with(user("barista").roles("STAFF"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff/finance/overview")
                .param("fromDate", businessDate.toString())
                .param("toDate", businessDate.minusDays(1).toString())
                .param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/staff/finance/overview")
                .param("fromDate", businessDate.minusDays(366).toString())
                .param("toDate", businessDate.toString())
                .param("timeZone", zone.getId())
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isBadRequest());
    }

    private CafeOrder completed(String name, String amount, PaymentMethod method, boolean paid) {
        BigDecimal total = new BigDecimal(amount);
        CafeOrder order = new CafeOrder("TAKEAWAY", null, total);
        order.addItem(new CafeOrderItem(UUID.randomUUID(), name, 1, total));
        order.transitionTo(OrderStatus.ACCEPTED);
        order.transitionTo(OrderStatus.PREPARING);
        order.transitionTo(OrderStatus.READY);
        order.complete(method, paid ? total : null, paid);
        return orders.saveAndFlush(order);
    }

    private CafeOrder cancelled(String name, String amount) {
        BigDecimal total = new BigDecimal(amount);
        CafeOrder order = new CafeOrder("TAKEAWAY", null, total);
        order.addItem(new CafeOrderItem(UUID.randomUUID(), name, 1, total));
        order.transitionTo(OrderStatus.CANCELLED);
        return orders.saveAndFlush(order);
    }

    private record OpenRequest(LocalDate businessDate, String timeZone, BigDecimal openingCash) {}
}
