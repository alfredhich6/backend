package com.aicafe.inventory;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.finance.Supplier;
import com.aicafe.finance.SupplierRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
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

@SpringBootTest
@AutoConfigureMockMvc
class InventoryCostCoverageIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("coverage-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("coverage-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void reportsPricedAndUnpricedReceiptQuantitySeparatelyByCurrency() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Coverage Supplier", null, null, null, null, null, null));
        String ingredientId = createIngredient("Milk", "ML");
        String locationId = createLocation("Cold store");
        String packId = createPack(ingredientId, supplier.getId().toString(), "1 litre carton", 1, "L");
        String eurPrice = createPrice(packId, "EUR", "1.20");
        String usdPrice = createPrice(packId, "USD", "1.40");

        receive(packId, eurPrice, locationId, 2);
        receive(packId, null, locationId, 1);
        receive(packId, usdPrice, locationId, 1);

        String today = LocalDate.now(java.time.ZoneOffset.UTC).toString();
        mvc.perform(get("/api/v1/staff/inventory/cost-coverage")
                .param("fromDate", today).param("toDate", today).param("timeZone", "UTC")
                .with(user("coverage-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.receiptCount").value(3))
            .andExpect(jsonPath("$.pricedReceiptCount").value(2))
            .andExpect(jsonPath("$.unpricedReceiptCount").value(1))
            .andExpect(jsonPath("$.totalQuantityBase").value(4000.0))
            .andExpect(jsonPath("$.pricedQuantityBase").value(3000.0))
            .andExpect(jsonPath("$.unpricedQuantityBase").value(1000.0))
            .andExpect(jsonPath("$.priceCoveragePercent").value(75.0))
            .andExpect(jsonPath("$.ingredients.length()").value(1))
            .andExpect(jsonPath("$.ingredients[0].currencies.length()").value(2))
            .andExpect(jsonPath("$.ingredients[0].currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.ingredients[0].currencies[0].observedWeightedPurchasePricePerBaseUnit").value(0.0012))
            .andExpect(jsonPath("$.ingredients[0].currencies[1].currency").value("USD"))
            .andExpect(jsonPath("$.ingredients[0].currencies[1].observedWeightedPurchasePricePerBaseUnit").value(0.0014));
    }

    @Test
    void reportIsManagerOnlyAndRejectsInvalidPeriodOrTimeZone() throws Exception {
        String today = LocalDate.now(java.time.ZoneOffset.UTC).toString();
        mvc.perform(get("/api/v1/staff/inventory/cost-coverage")
                .param("fromDate", today).param("toDate", today).param("timeZone", "UTC")
                .with(user("coverage-staff").roles("STAFF")))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/staff/inventory/cost-coverage")
                .param("fromDate", today).param("toDate", today).param("timeZone", "Mars/Olympus")
                .with(user("coverage-manager").roles("MANAGER")))
            .andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/staff/inventory/cost-coverage")
                .param("fromDate", LocalDate.now(java.time.ZoneOffset.UTC).plusDays(1).toString()).param("toDate", today).param("timeZone", "UTC")
                .with(user("coverage-manager").roles("MANAGER")))
            .andExpect(status().isBadRequest());
    }

    private void receive(String packId, String priceId, String locationId, int packCount) throws Exception {
        String payload = """
            {"requestId":"%s","purchasePackId":"%s","purchasePriceId":%s,"locationId":"%s","packCount":%d}
            """.formatted(UUID.randomUUID(), packId, priceId == null ? "null" : "\"" + priceId + "\"",
                locationId, packCount);
        mvc.perform(post("/api/v1/staff/inventory/receipts")
                .with(user("coverage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isCreated());
    }

    private String createIngredient(String name, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("coverage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"baseUnit\":\"" + unit + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createLocation(String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/locations")
                .with(user("coverage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createPack(String ingredientId, String supplierId, String label, int quantity, String unit) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/purchase-packs")
                .with(user("coverage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"ingredientId":"%s","supplierId":"%s","packLabel":"%s","packQuantity":%d,"packUnit":"%s"}
                    """.formatted(ingredientId, supplierId, label, quantity, unit)))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String createPrice(String packId, String currency, String amount) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/staff/inventory/purchase-packs/" + packId + "/prices")
                .with(user("coverage-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currency":"%s","pricePerPack":%s,"effectiveDate":"%s"}
                    """.formatted(currency, amount, LocalDate.now().minusDays(1))))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }
}
