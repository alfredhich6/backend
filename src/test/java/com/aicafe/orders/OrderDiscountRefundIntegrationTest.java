package com.aicafe.orders;

import com.aicafe.DatabaseTestData;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import java.math.BigDecimal;
import java.util.UUID;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class OrderDiscountRefundIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired OrderAdjustmentRepository adjustments;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("barista", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }


    @Test
    void managerCanApplyFixedDiscountToOneOrderItemWithoutExceedingItsLineValue() throws Exception {
        CafeOrder order = createOrder();
        UUID itemId = order.getItems().get(0).getId();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        mvc.perform(post(path + "/discounts").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000001\",\"method\":\"FIXED\",\"value\":1.25,\"itemId\":\"" + itemId + "\",\"reason\":\"Item courtesy\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].discountTotal").value(1.25))
            .andExpect(jsonPath("$.discountTotal").value(1.25))
            .andExpect(jsonPath("$.total").value(3.25))
            .andExpect(jsonPath("$.discounts[0].amountBefore").value(4.50))
            .andExpect(jsonPath("$.discounts[0].amountAfter").value(3.25));

        mvc.perform(post(path + "/discounts").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000002\",\"method\":\"FIXED\",\"value\":4,\"itemId\":\"" + itemId + "\",\"reason\":\"Excess item discount\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    void managerCanApplyPercentageDiscountAndCollectDiscountedTotal() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        mvc.perform(post(path + "/discounts").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000003\",\"method\":\"PERCENTAGE\",\"value\":10,\"reason\":\"Service recovery\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.subtotal").value(4.50))
            .andExpect(jsonPath("$.discountTotal").value(0.45)).andExpect(jsonPath("$.total").value(4.05))
            .andExpect(jsonPath("$.discounts.length()").value(1));

        advanceToReady(path);
        mvc.perform(patch(path + "/status").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CASH\",\"amount\":4.05}}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.paidAmount").value(4.05));
    }

    @Test
    void staffCannotApplyDiscountAndCompletedOrderCannotBeDiscounted() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        mvc.perform(post(path + "/discounts").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000004\",\"method\":\"FIXED\",\"value\":1,\"reason\":\"Courtesy\"}"))
            .andExpect(status().isForbidden());
        advanceToReady(path);
        mvc.perform(patch(path + "/status").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CASH\",\"amount\":4.50}}"))
            .andExpect(status().isOk());
        mvc.perform(post(path + "/discounts").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000005\",\"method\":\"FIXED\",\"value\":1,\"reason\":\"Late adjustment\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    void partialRefundsCannotExceedAmountActuallyCollected() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        advanceToReady(path);
        mvc.perform(patch(path + "/status").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CARD\",\"amount\":4.50}}"))
            .andExpect(status().isOk());

        mvc.perform(post(path + "/refunds").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000006\",\"amount\":2.00,\"method\":\"CARD\",\"reason\":\"Returned drink\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.refundedAmount").value(2.00));
        mvc.perform(post(path + "/refunds").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000007\",\"amount\":2.50,\"method\":\"CARD\",\"reason\":\"Remaining refund\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.refundedAmount").value(4.50));
        mvc.perform(post(path + "/refunds").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000008\",\"amount\":0.01,\"method\":\"CARD\",\"reason\":\"Excess\"}"))
            .andExpect(status().isConflict());
    }


    @Test
    void financeSeparatesGrossSubtotalDiscountedNetSalesAndRefunds() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        mvc.perform(post(path + "/discounts").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000009\",\"method\":\"PERCENTAGE\",\"value\":10,\"reason\":\"Loyalty discount\"}"))
            .andExpect(status().isOk());
        advanceToReady(path);
        mvc.perform(patch(path + "/status").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CARD\",\"amount\":4.05}}"))
            .andExpect(status().isOk());
        mvc.perform(post(path + "/refunds").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"00000000-0000-4000-8000-000000000010\",\"amount\":1.00,\"method\":\"CARD\",\"reason\":\"Partial refund\"}"))
            .andExpect(status().isOk());

        String today = LocalDate.now(ZoneOffset.UTC).toString();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/staff/finance/overview")
                .param("fromDate", today).param("toDate", today).param("timeZone", "UTC")
                .with(user("owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.grossSubtotal").value(4.50))
            .andExpect(jsonPath("$.discountTotal").value(0.45))
            .andExpect(jsonPath("$.netSales").value(org.hamcrest.Matchers.nullValue()))
           .andExpect(jsonPath("$.taxAssessmentStatus").value("NOT_CONFIGURED"))
           .andExpect(jsonPath("$.taxNotAssessedOrderCount").value(1))
            .andExpect(jsonPath("$.refundTotal").value(1.00))
            .andExpect(jsonPath("$.refunds.length()").value(1));
    }


    @Test
    void discountRetryWithSameRequestIdIsAppliedOnceAndChangedPayloadConflicts() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        String id = "10000000-0000-4000-8000-000000000001";
        String payload = "{\"requestId\":\""+id+"\",\"method\":\"FIXED\",\"value\":1.00,\"reason\":\"Courtesy\"}";
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(path + "/discounts").with(user("owner").roles("MANAGER")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.discounts.length()").value(1))
                .andExpect(jsonPath("$.total").value(3.50));
        }
        mvc.perform(post(path + "/discounts").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload.replace("\"value\":1.00", "\"value\":2.00")))
            .andExpect(status().isConflict());
    }

    @Test
    void refundRetryWithSameRequestIdIsRecordedOnceAndChangedPayloadConflicts() throws Exception {
        CafeOrder order = createOrder();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        advanceToReady(path);
        mvc.perform(patch(path + "/status").with(user("barista").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CARD\",\"amount\":4.50}}"))
            .andExpect(status().isOk());
        String id = "20000000-0000-4000-8000-000000000001";
        String payload = "{\"requestId\":\""+id+"\",\"amount\":1.00,\"method\":\"CARD\",\"reason\":\"Refund\"}";
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(path + "/refunds").with(user("owner").roles("MANAGER")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.refundedAmount").value(1.00))
                .andExpect(jsonPath("$.refunds.length()").value(1));
        }
        mvc.perform(post(path + "/refunds").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload.replace("\"amount\":1.00", "\"amount\":2.00")))
            .andExpect(status().isConflict());
    }

    @Test
    void managerCanReverseAnItemDiscountOnceWithAnAppendOnlyAuditRecord() throws Exception {
        CafeOrder order = createOrder();
        UUID itemId = order.getItems().get(0).getId();
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        mvc.perform(post(path + "/discounts").with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"30000000-0000-4000-8000-000000000001\",\"method\":\"FIXED\",\"value\":1.00,\"itemId\":\""+itemId+"\",\"reason\":\"Courtesy\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3.50));
        UUID discountId = adjustments.findAllByOrder_IdOrderByRecordedAtAsc(order.getId()).get(0).getId();
        String reversePath = path + "/discounts/" + discountId + "/reversal";
        String payload = "{\"requestId\":\"30000000-0000-4000-8000-000000000002\",\"reason\":\"Applied in error\"}";
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(reversePath).with(user("owner").roles("MANAGER")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(4.50))
                .andExpect(jsonPath("$.discountTotal").value(0.00))
                .andExpect(jsonPath("$.discounts.length()").value(2))
                .andExpect(jsonPath("$.discounts[1].adjustmentType").value("DISCOUNT_REVERSAL"))
                .andExpect(jsonPath("$.discounts[1].reversalOfId").value(discountId.toString()));
        }
        mvc.perform(post(reversePath).with(user("owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"30000000-0000-4000-8000-000000000003\",\"reason\":\"Second reversal\"}"))
            .andExpect(status().isConflict());
        org.junit.jupiter.api.Assertions.assertEquals(2,
            adjustments.findAllByOrder_IdOrderByRecordedAtAsc(order.getId()).size());
    }

    private CafeOrder createOrder() {
        CafeOrder order = new CafeOrder("TAKEAWAY", "Guest", new BigDecimal("4.50"));
        order.addItem(new CafeOrderItem(UUID.randomUUID(), "Latte", 1, new BigDecimal("4.50")));
        return orders.saveAndFlush(order);
    }

    private void advanceToReady(String path) throws Exception {
        for (String stage : new String[] {"ACCEPTED", "PREPARING", "READY"}) {
            mvc.perform(patch(path + "/status").with(user("barista").roles("STAFF")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + stage + "\"}"))
                .andExpect(status().isOk());
        }
    }
}
