package com.aicafe.purchasing;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.finance.Supplier;
import com.aicafe.finance.SupplierRepository;
import com.aicafe.inventory.Ingredient;
import com.aicafe.inventory.IngredientPurchasePack;
import com.aicafe.inventory.IngredientPurchasePackRepository;
import com.aicafe.inventory.IngredientRepository;
import com.aicafe.inventory.InventoryLocation;
import com.aicafe.inventory.InventoryLocationRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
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
class PurchasingInventoryMappingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired IngredientRepository ingredients;
    @Autowired IngredientPurchasePackRepository packs;
    @Autowired InventoryLocationRepository locations;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("mapping-manager", encoder.encode("a-strong-password-123"), StaffRole.MANAGER));
    }

    private Supplier supplier(String name) {
        return suppliers.saveAndFlush(new Supplier(name, "Accounts", name.toLowerCase().replace(" ", "") + "@example.test",
            "+49 30 555 0112", null, null, null));
    }

    private String createSubmittedOrder(Supplier supplier, String unit) throws Exception {
        String body = "{\"supplierId\":\"" + supplier.getId() + "\",\"orderDate\":\"2026-12-31\","
            + "\"currency\":\"EUR\",\"lines\":[{\"description\":\"Coffee beans\",\"quantity\":4,"
            + "\"unit\":\"" + unit + "\",\"unitPrice\":18.50}]}";
        MvcResult created = mvc.perform(post("/api/v1/staff/purchasing/orders")
                .with(user("mapping-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        String id = mapper.readTree(created.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + id + "/submit")
                .with(user("mapping-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk());
        return id;
    }

    private IngredientPurchasePack pack(Supplier supplier, String packUnit) {
        Ingredient ingredient = ingredients.saveAndFlush(new Ingredient("Coffee beans " + supplier.getName(), "G", null));
        return packs.saveAndFlush(new IngredientPurchasePack(ingredient, supplier, "One " + packUnit + " pack",
            java.math.BigDecimal.ONE, packUnit, new java.math.BigDecimal("1000")));
    }

    private InventoryLocation location() {
        return locations.saveAndFlush(new InventoryLocation("Main storage", null));
    }

    @Test
    void managerCanMapSubmittedOrderLineToSameSupplierPackAndStockLocation() throws Exception {
        Supplier supplier = supplier("Mapping Roastery");
        String orderId = createSubmittedOrder(supplier, "KG");
        JsonNode order = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId)
                .with(user("mapping-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String lineId = order.get("lines").get(0).get("id").asText();
        IngredientPurchasePack pack = pack(supplier, "KG");
        InventoryLocation location = location();

        mvc.perform(put("/api/v1/staff/purchasing/orders/" + orderId + "/lines/" + lineId + "/inventory-mapping")
                .with(user("mapping-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purchasePackId\":\"" + pack.getId() + "\",\"locationId\":\"" + location.getId() + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lines[0].inventoryPurchasePackId").value(pack.getId().toString()))
            .andExpect(jsonPath("$.lines[0].inventoryIngredientName").value("Coffee beans Mapping Roastery"))
            .andExpect(jsonPath("$.lines[0].inventoryLocationName").value("Main storage"));
    }

    @Test
    void rejectsPackFromDifferentSupplierAndMismatchedOrderUnit() throws Exception {
        Supplier supplier = supplier("Primary Roastery");
        Supplier otherSupplier = supplier("Other Roastery");
        String orderId = createSubmittedOrder(supplier, "KG");
        JsonNode order = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId)
                .with(user("mapping-manager").roles("MANAGER")))
            .andReturn().getResponse().getContentAsString());
        String lineId = order.get("lines").get(0).get("id").asText();
        IngredientPurchasePack otherPack = pack(otherSupplier, "KG");
        InventoryLocation location = location();

        mvc.perform(put("/api/v1/staff/purchasing/orders/" + orderId + "/lines/" + lineId + "/inventory-mapping")
                .with(user("mapping-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purchasePackId\":\"" + otherPack.getId() + "\",\"locationId\":\"" + location.getId() + "\"}"))
            .andExpect(status().isBadRequest());

        IngredientPurchasePack wrongUnitPack = pack(supplier, "G");
        mvc.perform(put("/api/v1/staff/purchasing/orders/" + orderId + "/lines/" + lineId + "/inventory-mapping")
                .with(user("mapping-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purchasePackId\":\"" + wrongUnitPack.getId() + "\",\"locationId\":\"" + location.getId() + "\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void mappingCannotBeChangedAfterDeliveryHasBeenRecorded() throws Exception {
        Supplier supplier = supplier("Received Roastery");
        String orderId = createSubmittedOrder(supplier, "KG");
        JsonNode order = mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/" + orderId)
                .with(user("mapping-manager").roles("MANAGER")))
            .andReturn().getResponse().getContentAsString());
        String lineId = order.get("lines").get(0).get("id").asText();
        String receipt = "{\"requestKey\":\"mapping-receipt-01\",\"receivedAt\":\""
            + Instant.now().minusSeconds(30) + "\",\"lines\":[{\"purchaseOrderLineId\":\"" + lineId + "\",\"quantity\":1}]}";
        mvc.perform(post("/api/v1/staff/purchasing/orders/" + orderId + "/receipts")
                .with(user("mapping-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(receipt))
            .andExpect(status().isCreated());

        IngredientPurchasePack pack = pack(supplier, "KG");
        InventoryLocation location = location();
        mvc.perform(put("/api/v1/staff/purchasing/orders/" + orderId + "/lines/" + lineId + "/inventory-mapping")
                .with(user("mapping-manager").roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purchasePackId\":\"" + pack.getId() + "\",\"locationId\":\"" + location.getId() + "\"}"))
            .andExpect(status().isConflict());
    }
}
