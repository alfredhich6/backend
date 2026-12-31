package com.aicafe.orders;

import com.aicafe.DatabaseTestData;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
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
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class OrderDiscountRefundIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("discount-owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("discount-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    private CafeOrder createOrder() {
        CafeOrder order = new CafeOrder("TAKEAWAY", "Guest", new BigDecimal("4.50"));
        order.addItem(new CafeOrderItem(UUID.randomUUID(), "Cappuccino", 1, new BigDecimal("4.50")));
        return orders.saveAndFlush(order);
    }

    private void advanceToReady(CafeOrder order) throws Exception {
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/status";
        update(path, "{\"status\":\"ACCEPTED\"}").andExpect(status().isOk());
        update(path, "{\"status\":\"PREPARING\"}").andExpect(status().isOk());
        update(path, "{\"status\":\"READY\"}").andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions update(String path, String body) throws Exception {
        return mvc.perform(patch(path).with(user("discount-staff").roles("STAFF")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private org.springframework.test.web.servlet.ResultActions managerPost(String path, String body) throws Exception {
        return mvc.perform(post(path).with(user("discount-owner").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void completePaid(CafeOrder order, String amount) throws Exception {
        advanceToReady(order);
        update("/api/v1/staff/orders/" + order.getPublicId() + "/status",
            "{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CASH\",\"amount\":" + amount + "}}")
            .andExpect(status().isOk());
    }

    @Test
    void managerCanApplyPercentageDiscountBeforePaymentAndPaymentUsesDiscountedTotal() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        managerPost(path + "/discount",
            "{\"type\":\"PERCENTAGE\",\"value\":10,\"reason\":\"Loyalty reward\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subtotal").value(4.50))
            .andExpect(jsonPath("$.discountAmount").value(0.45))
            .andExpect(jsonPath("$.discountType").value("PERCENTAGE"))
            .andExpect(jsonPath("$.discountValue").value(10.0))
            .andExpect(jsonPath("$.discountReason").value("Loyalty reward"))
            .andExpect(jsonPath("$.discountAppliedBy").value("discount-owner"))
            .andExpect(jsonPath("$.total").value(4.05));

        managerPost(path + "/discount",
            "{\"type\":\"PERCENTAGE\",\"value\":10,\"reason\":\"Loyalty reward\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.discountAmount").value(0.45))
            .andExpect(jsonPath("$.total").value(4.05));

        managerPost(path + "/discount",
            "{\"type\":\"FIXED_AMOUNT\",\"value\":1.00,\"reason\":\"Second discount\"}")
            .andExpect(status().isConflict());

        completePaid(order, "4.05");
        mvc.perform(get("/api/v1/orders/" + order.getPublicId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subtotal").value(4.50))
            .andExpect(jsonPath("$.discountAmount").value(0.45))
            .andExpect(jsonPath("$.total").value(4.05))
            .andExpect(jsonPath("$.paymentStatus").value("PAID"));
    }

    @Test
    void fixedAmountDiscountIsAuditedAndDiscountCannotBeAppliedAfterPayment() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        managerPost(path + "/discount",
            "{\"type\":\"FIXED_AMOUNT\",\"value\":1.25,\"reason\":\"Service recovery\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.discountAmount").value(1.25))
            .andExpect(jsonPath("$.total").value(3.25));
        completePaid(order, "3.25");

        managerPost(path + "/discount",
            "{\"type\":\"PERCENTAGE\",\"value\":5,\"reason\":\"Too late\"}")
            .andExpect(status().isConflict());
    }

    @Test
    void fullDiscountCreatesCompedOrderWithoutInventingARecordedPayment() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        managerPost(path + "/discount",
            "{\"type\":\"PERCENTAGE\",\"value\":100,\"reason\":\"Manager approved complimentary order\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(0.00))
            .andExpect(jsonPath("$.discountAmount").value(4.50));

        advanceToReady(order);
        update(path + "/status", "{\"status\":\"COMPLETED\",\"payment\":{\"paid\":false}}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.paymentStatus").value("COMPED"))
            .andExpect(jsonPath("$.paidAmount").value(0.00));
    }

    @Test
    void partialAndFullRefundsAreRecordedAndCannotExceedTheAmountPaid() throws Exception {
        CafeOrder order = createOrder();
        completePaid(order, "4.50");
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/refunds";

        managerPost(path,
            "{\"requestKey\":\"refund-partial-1\",\"amount\":1.50,\"method\":\"CARD\",\"reason\":\"Customer returned one drink\",\"reference\":\"REF-001\"}")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.paymentStatus").value("PARTIALLY_REFUNDED"))
            .andExpect(jsonPath("$.refundedAmount").value(1.50))
            .andExpect(jsonPath("$.remainingRefundableAmount").value(3.00))
            .andExpect(jsonPath("$.refunds.length()").value(1))
            .andExpect(jsonPath("$.refunds[0].reason").value("Customer returned one drink"));

        managerPost(path,
            "{\"requestKey\":\"refund-partial-2\",\"amount\":3.00,\"method\":\"CASH\",\"reason\":\"Refund remaining balance\"}")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.paymentStatus").value("REFUNDED"))
            .andExpect(jsonPath("$.refundedAmount").value(4.50))
            .andExpect(jsonPath("$.remainingRefundableAmount").value(0.00))
            .andExpect(jsonPath("$.refunds.length()").value(2));

        managerPost(path,
            "{\"requestKey\":\"refund-over-1\",\"amount\":0.01,\"method\":\"CASH\",\"reason\":\"Over refund attempt\"}")
            .andExpect(status().isConflict());
    }

    @Test
    void retryingTheSameRefundRequestDoesNotRefundTwice() throws Exception {
        CafeOrder order = createOrder();
        completePaid(order, "4.50");
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/refunds";
        String body = "{\"requestKey\":\"refund-retry-stable\",\"amount\":1.50,\"method\":\"CARD\","
            + "\"reason\":\"Retry-safe refund\"}";
        managerPost(path, body)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.refundedAmount").value(1.50))
            .andExpect(jsonPath("$.refunds.length()").value(1));
        managerPost(path, body)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.refundedAmount").value(1.50))
            .andExpect(jsonPath("$.refunds.length()").value(1));

        managerPost(path, "{\"requestKey\":\"refund-retry-stable\",\"amount\":2.00,"
                + "\"method\":\"CARD\",\"reason\":\"Changed amount\"}")
            .andExpect(status().isConflict());
    }

    @Test
    void onlyManagersCanApplyDiscountsOrRefundsAndUnpaidOrdersCannotBeRefunded() throws Exception {
        CafeOrder order = createOrder();
        String base = "/api/v1/staff/orders/" + order.getPublicId();
        mvc.perform(post(base + "/discount").with(user("discount-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"PERCENTAGE\",\"value\":5,\"reason\":\"Staff attempted\"}"))
            .andExpect(status().isForbidden());

        advanceToReady(order);
        update(base + "/status", "{\"status\":\"COMPLETED\",\"payment\":{\"paid\":false}}")
            .andExpect(status().isOk());
        managerPost(base + "/refunds",
            "{\"requestKey\":\"refund-unpaid-1\",\"amount\":1.00,\"method\":\"CASH\",\"reason\":\"No payment was collected\"}")
            .andExpect(status().isConflict());
    }

    @Test
    void discountCannotExceedSubtotalOrBeZero() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId() + "/discount";
        managerPost(path, "{\"type\":\"FIXED_AMOUNT\",\"value\":4.51,\"reason\":\"Too much\"}")
            .andExpect(status().isConflict());
        managerPost(path, "{\"type\":\"FIXED_AMOUNT\",\"value\":0,\"reason\":\"Zero\"}")
            .andExpect(status().isBadRequest());
    }
}
