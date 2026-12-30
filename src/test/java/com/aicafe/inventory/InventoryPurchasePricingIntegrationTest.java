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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
class InventoryPurchasePricingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("pricing-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
        users.saveAndFlush(new StaffUser("pricing-staff", encoder.encode("another-strong-password"), StaffRole.STAFF));
    }

    @Test
    void recordsPackConversionsAndAppendOnlySupplierPriceHistory() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Fresh Foods", null, null, null, null, null, null));
        MvcResult ingredientResult = mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("pricing-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Coffee beans","baseUnit":"G"}
                    """))
            .andExpect(status().isCreated()).andReturn();
        UUID ingredientId = UUID.fromString(mapper.readTree(ingredientResult.getResponse().getContentAsString()).get("id").asText());

        MvcResult packResult = mvc.perform(post("/api/v1/staff/inventory/purchase-packs")
                .with(user("pricing-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"ingredientId":"%s","supplierId":"%s","packLabel":"10 kg bag","packQuantity":10,"packUnit":"KG"}
                    """.formatted(ingredientId, supplier.getId())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.baseQuantity").value(10000.000000))
            .andExpect(jsonPath("$.packUnit").value("KG"))
            .andReturn();
        String packId = mapper.readTree(packResult.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(post("/api/v1/staff/inventory/purchase-packs/" + packId + "/prices")
                .with(user("pricing-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currency":"EUR","pricePerPack":42.50,"effectiveDate":"2026-12-01","invoiceReference":"INV-100"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.currency").value("EUR"))
            .andExpect(jsonPath("$.recordedBy").value("pricing-manager"));

        mvc.perform(post("/api/v1/staff/inventory/purchase-packs/" + packId + "/prices")
                .with(user("pricing-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currency":"EUR","pricePerPack":45.00,"effectiveDate":"2026-12-20","invoiceReference":"INV-120"}
                    """))
            .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/staff/inventory/purchase-packs/" + packId + "/prices")
                .with(user("pricing-manager").roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].pricePerPack").value(45.00))
            .andExpect(jsonPath("$[1].pricePerPack").value(42.50));
    }

    @Test
    void rejectsDimensionMismatchAndStaffCannotReadPurchasePrices() throws Exception {
        Supplier supplier = suppliers.saveAndFlush(new Supplier("Dairy Supplier", null, null, null, null, null, null));
        MvcResult ingredientResult = mvc.perform(post("/api/v1/staff/inventory/ingredients")
                .with(user("pricing-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Milk","baseUnit":"ML"}
                    """))
            .andExpect(status().isCreated()).andReturn();
        UUID ingredientId = UUID.fromString(mapper.readTree(ingredientResult.getResponse().getContentAsString()).get("id").asText());

        mvc.perform(post("/api/v1/staff/inventory/purchase-packs")
                .with(user("pricing-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"ingredientId":"%s","supplierId":"%s","packLabel":"1 kg pack","packQuantity":1,"packUnit":"KG"}
                    """.formatted(ingredientId, supplier.getId())))
            .andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/staff/inventory/purchase-packs")
                .with(user("pricing-staff").roles("STAFF")))
            .andExpect(status().isForbidden());
    }
}
