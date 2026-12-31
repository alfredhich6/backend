package com.aicafe.finance;

import com.aicafe.DatabaseTestData;
import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import java.math.BigDecimal;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class TaxAndTipsIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired TaxSettingsService taxSettings;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("tax-owner", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("tax-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
        taxSettings.update(false, "Tax", BigDecimal.ZERO, "EXCLUSIVE", "test");
    }

    @Test
    void managerCanConfigureTaxAndStaffCannotChangeIt() throws Exception {
        mvc.perform(get("/api/v1/staff/finance/tax-settings").with(user("tax-owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.configured").value(false));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/staff/finance/tax-settings")
                .with(user("tax-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"configured\":true,\"name\":\"VAT\",\"rate\":20,\"pricingMode\":\"EXCLUSIVE\"}"))
            .andExpect(status().isForbidden());

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/staff/finance/tax-settings")
                .with(user("tax-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"configured\":true,\"name\":\"VAT\",\"rate\":20,\"pricingMode\":\"EXCLUSIVE\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.configured").value(true))
            .andExpect(jsonPath("$.name").value("VAT"))
            .andExpect(jsonPath("$.rate").value(20))
            .andExpect(jsonPath("$.pricingMode").value("EXCLUSIVE"));
    }

    @Test
    void exclusiveTaxDiscountAndTipAreCalculatedAndReportedSeparately() throws Exception {
        taxSettings.update(true, "VAT", new BigDecimal("20.0000"), "EXCLUSIVE", "tax-owner");
        CafeOrder order = createOrder(new BigDecimal("100.00"));
        String path = "/api/v1/staff/orders/" + order.getPublicId();

        mvc.perform(post(path + "/discounts").with(user("tax-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"10000000-0000-4000-8000-000000000001\",\"method\":\"FIXED\",\"value\":10,\"reason\":\"Courtesy\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subtotal").value(100.00))
            .andExpect(jsonPath("$.discountTotal").value(10.00))
            .andExpect(jsonPath("$.taxAmount").value(18.00))
            .andExpect(jsonPath("$.total").value(108.00));

        advanceToReady(path);
        mvc.perform(patch(path + "/status").with(user("tax-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CASH\",\"amount\":113.00,\"tipAmount\":5.00}}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.paidAmount").value(113.00))
            .andExpect(jsonPath("$.tipAmount").value(5.00))
            .andExpect(jsonPath("$.taxAmount").value(18.00));

        String today = LocalDate.now(ZoneOffset.UTC).toString();
        mvc.perform(get("/api/v1/staff/finance/overview").param("fromDate", today)
                .param("toDate", today).param("timeZone", "UTC")
                .with(user("tax-owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.taxCollected").value(18.00))
            .andExpect(jsonPath("$.tipsCollected").value(5.00))
            .andExpect(jsonPath("$.netSales").value(90.00));
    }

    @Test
    void inclusiveTaxAndZeroRateAreDistinguishedFromUnconfiguredTax() throws Exception {
        taxSettings.update(true, "VAT", new BigDecimal("20.0000"), "INCLUSIVE", "tax-owner");
        CafeOrder inclusive = createOrder(new BigDecimal("120.00"));
        org.junit.jupiter.api.Assertions.assertEquals(new BigDecimal("120.00"), inclusive.getTotal());
        org.junit.jupiter.api.Assertions.assertEquals(new BigDecimal("20.00"), inclusive.getTaxAmount());

        taxSettings.update(true, "VAT", BigDecimal.ZERO, "EXCLUSIVE", "tax-owner");
        CafeOrder zeroRate = createOrder(new BigDecimal("50.00"));
        org.junit.jupiter.api.Assertions.assertTrue(zeroRate.isTaxConfigured());
        org.junit.jupiter.api.Assertions.assertEquals(new BigDecimal("0.00"), zeroRate.getTaxAmount());
        org.junit.jupiter.api.Assertions.assertEquals(new BigDecimal("50.00"), zeroRate.getTotal());

        taxSettings.update(false, "Tax", BigDecimal.ZERO, "EXCLUSIVE", "tax-owner");
        CafeOrder notConfigured = createOrder(new BigDecimal("50.00"));
        org.junit.jupiter.api.Assertions.assertFalse(notConfigured.isTaxConfigured());
        org.junit.jupiter.api.Assertions.assertNull(notConfigured.getTaxRate());
        org.junit.jupiter.api.Assertions.assertEquals(new BigDecimal("50.00"), notConfigured.getTotal());
    }

    @Test
    void partialRefundAllocatesTaxAndTipProportionally() throws Exception {
        taxSettings.update(true, "VAT", new BigDecimal("20.0000"), "EXCLUSIVE", "tax-owner");
        CafeOrder order = createOrder(new BigDecimal("100.00"));
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        advanceToReady(path);
        mvc.perform(patch(path + "/status").with(user("tax-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CASH\",\"amount\":125.00,\"tipAmount\":5.00}}"))
            .andExpect(status().isOk());

        mvc.perform(post(path + "/refunds").with(user("tax-owner").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"10000000-0000-4000-8000-000000000002\",\"amount\":25.00,\"method\":\"CARD\",\"reason\":\"Partial refund\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.refunds[0].taxAmount").value(4.00))
            .andExpect(jsonPath("$.refunds[0].tipAmount").value(1.00));
    }


    @Test
    void financeDoesNotTreatUnconfiguredTaxAsZeroWhenCalculatingNetSales() throws Exception {
        CafeOrder order = createOrder(new BigDecimal("50.00"));
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        advanceToReady(path);
        mvc.perform(patch(path + "/status").with(user("tax-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CASH\",\"amount\":125.00,\"tipAmount\":5.00}}"))
            .andExpect(status().isOk());

        String today = LocalDate.now(ZoneOffset.UTC).toString();
        mvc.perform(get("/api/v1/staff/finance/overview").param("fromDate", today)
                .param("toDate", today).param("timeZone", "UTC")
                .with(user("tax-owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.taxAssessmentStatus").value("NOT_CONFIGURED"))
            .andExpect(jsonPath("$.taxNotAssessedOrderCount").value(1))
            .andExpect(jsonPath("$.netSales").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.grossSales").value(50.00));
    }

    @Test
    void configuredZeroPercentTaxIsAssessedAndAllowsNetSalesReporting() throws Exception {
        taxSettings.update(true, "VAT", BigDecimal.ZERO, "EXCLUSIVE", "tax-owner");
        CafeOrder order = createOrder(new BigDecimal("50.00"));
        String path = "/api/v1/staff/orders/" + order.getPublicId();
        advanceToReady(path);
        mvc.perform(patch(path + "/status").with(user("tax-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CASH\",\"amount\":125.00,\"tipAmount\":5.00}}"))
            .andExpect(status().isOk());

        String today = LocalDate.now(ZoneOffset.UTC).toString();
        mvc.perform(get("/api/v1/staff/finance/overview").param("fromDate", today)
                .param("toDate", today).param("timeZone", "UTC")
                .with(user("tax-owner").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.taxAssessmentStatus").value("ASSESSED"))
            .andExpect(jsonPath("$.taxAssessedOrderCount").value(1))
            .andExpect(jsonPath("$.taxNotAssessedOrderCount").value(0))
            .andExpect(jsonPath("$.netSales").value(50.00));
    }

    private CafeOrder createOrder(BigDecimal subtotal) {
        CafeOrder order = new CafeOrder("TAKEAWAY", "Tax test", subtotal);
        TaxSettingsService.TaxSettings settings = taxSettings.current();
        order.configureTax(settings.configured(), settings.name(), settings.rate(), settings.pricingMode());
        return orders.saveAndFlush(order);
    }

    private void advanceToReady(String path) throws Exception {
        mvc.perform(patch(path + "/status").with(user("tax-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACCEPTED\"}"))
            .andExpect(status().isOk());
        mvc.perform(patch(path + "/status").with(user("tax-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PREPARING\"}"))
            .andExpect(status().isOk());
        mvc.perform(patch(path + "/status").with(user("tax-staff").roles("STAFF")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"READY\"}"))
            .andExpect(status().isOk());
    }
}
