package com.aicafe.finance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.inventory.Ingredient;
import com.aicafe.inventory.IngredientRepository;
import com.aicafe.inventory.InventoryLocation;
import com.aicafe.inventory.InventoryLocationRepository;
import com.aicafe.inventory.InventoryValuationEvent;
import com.aicafe.inventory.InventoryValuationEventRepository;
import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.PaymentMethod;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class AccountingInventoryPostingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired IngredientRepository ingredients;
    @Autowired InventoryLocationRepository locations;
    @Autowired InventoryValuationEventRepository valuationEvents;
    @Autowired CafeOrderRepository orders;
    @Autowired AccountingInventoryPostingService inventoryPosting;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("inventory-ledger-manager",encoder.encode("a-strong-password-123"),StaffRole.MANAGER));
    }

    @Test void pricedReceiptRemainsRecordedWhenMappingIsMissingAndCanBeRetriedOnce() throws Exception {
        Ingredient ingredient=ingredients.saveAndFlush(new Ingredient("Coffee beans","KG",null));
        InventoryLocation location=locations.saveAndFlush(new InventoryLocation("Main storage",null));
        UUID eventRequest=UUID.randomUUID();
        InventoryValuationEvent event=valuationEvents.saveAndFlush(new InventoryValuationEvent(eventRequest,"receipt-fingerprint",
            ingredient,location,new BigDecimal("1.000000000"),new BigDecimal("12.50"),"EUR",BigDecimal.ONE,
            LocalDate.now(ZoneOffset.UTC),"Supplier invoice INV-100",new BigDecimal("12.50"),
            new BigDecimal("1.000000000"),new BigDecimal("12.500000000"),"EUR","Receipt INV-100","inventory-ledger-manager"));
        String inventoryAsset=createAccount("1300","Inventory asset","ASSET");
        createMapping("INVENTORY_ASSET",inventoryAsset);
        inventoryPosting.postValuationEvent(event,"inventory-ledger-manager");
        MvcResult blocked=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings").with(user("inventory-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].sourceType").value("INVENTORY_EVENT"))
            .andExpect(jsonPath("$[0].status").value("BLOCKED"))
            .andExpect(jsonPath("$[0].detail").value(org.hamcrest.Matchers.containsString("GOODS_RECEIVED_NOT_INVOICED"))).andReturn();
        String postingId=mapper.readTree(blocked.getResponse().getContentAsString()).get(0).get("id").asText();
        String clearing=createAccount("2100","Goods received not invoiced","LIABILITY");
        createMapping("GOODS_RECEIVED_NOT_INVOICED",clearing);
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
            .with(user("inventory-ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
            .with(user("inventory-ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(get("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/attempts")
            .with(user("inventory-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/staff/finance/accounting/journals").param("fromDate",today()).param("toDate",today())
            .with(user("inventory-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].sourceType").value("INVENTORY_EVENT"))
            .andExpect(jsonPath("$[0].lines[0].debit").value(12.50))
            .andExpect(jsonPath("$[0].lines[1].credit").value(12.50));
    }

    @Test void inventoryCogsPostsOnlyActualValuedIssuesAndExcludesEstimatedShortageCost() throws Exception {
        Ingredient ingredient=ingredients.saveAndFlush(new Ingredient("Coffee beans","KG",null));
        InventoryLocation location=locations.saveAndFlush(new InventoryLocation("Bar storage",null));
        CafeOrder order=new CafeOrder("TAKEAWAY","COGS test",new BigDecimal("10.00"));
        order.snapshotSalesCurrency("EUR");
        order.transitionTo(com.aicafe.orders.OrderStatus.ACCEPTED);
        order.transitionTo(com.aicafe.orders.OrderStatus.PREPARING);
        order.transitionTo(com.aicafe.orders.OrderStatus.READY);
        order.complete(PaymentMethod.CASH,new BigDecimal("10.00"),true);
        order.markInventoryCostingPartiallyCosted(new BigDecimal("4.000000000"),"EUR",
            "Actual valued issue EUR 3.50; estimated shortage EUR 0.50.");
        order=orders.saveAndFlush(order);
        valuationEvents.saveAndFlush(new InventoryValuationEvent(UUID.randomUUID(),"sale-issue-fingerprint",
            ingredient,location,"SALE_ISSUE",new BigDecimal("-0.100000000"),new BigDecimal("-3.500000000"),
            new BigDecimal("0.900000000"),new BigDecimal("21.500000000"),"EUR",
            "Order "+order.getPublicId(),"Actual valued issue","inventory-ledger-manager"));
        String cogs=createAccount("5100","Ingredient COGS","EXPENSE");
        String asset=createAccount("1300","Inventory asset","ASSET");
        createMapping("INGREDIENT_COGS",cogs);
        createMapping("INVENTORY_ASSET",asset);
        inventoryPosting.postOrderCogs(order,"inventory-ledger-manager");
        mvc.perform(get("/api/v1/staff/finance/accounting/source-postings").with(user("inventory-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].sourceType").value("ORDER_COGS"))
            .andExpect(jsonPath("$[0].status").value("POSTED"))
            .andExpect(jsonPath("$[0].detail").value(org.hamcrest.Matchers.containsString("estimated shortage cost (0.50 EUR)")));
        mvc.perform(get("/api/v1/staff/finance/accounting/journals").param("fromDate",today()).param("toDate",today())
            .with(user("inventory-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].sourceType").value("ORDER_COGS"))
            .andExpect(jsonPath("$[0].lines[0].debit").value(3.50))
            .andExpect(jsonPath("$[0].lines[1].credit").value(3.50));
    }

    private String createAccount(String code,String name,String type) throws Exception {
        MvcResult result=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user("inventory-ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\""+code+"\",\"name\":\""+name+"\",\"type\":\""+type+"\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private void createMapping(String key,String accountId) throws Exception {
        String body="{\"mappingKey\":\""+key+"\",\"accountId\":\""+accountId+"\",\"effectiveFrom\":\""+today()+"\",\"reason\":\"Inventory accounting setup\",\"requestId\":\""+UUID.randomUUID()+"\"}";
        mvc.perform(post("/api/v1/staff/finance/accounting/mappings").with(user("inventory-ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
    }
    private String today(){return LocalDate.now(ZoneOffset.UTC).toString();}
}
