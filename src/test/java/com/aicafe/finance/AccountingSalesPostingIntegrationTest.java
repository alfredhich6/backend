package com.aicafe.finance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aicafe.DatabaseTestData;
import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import com.aicafe.orders.OrderStatus;
import com.aicafe.orders.PaymentMethod;
import com.aicafe.inventory.Ingredient;
import com.aicafe.inventory.IngredientRepository;
import com.aicafe.inventory.InventoryLocation;
import com.aicafe.inventory.InventoryLocationRepository;
import com.aicafe.inventory.InventoryValuationEvent;
import com.aicafe.inventory.InventoryValuationEventRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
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
class AccountingSalesPostingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CafeOrderRepository orders;
    @Autowired IngredientRepository ingredients;
    @Autowired InventoryLocationRepository locations;
    @Autowired InventoryValuationEventRepository valuationEvents;
    @Autowired AccountingSalesPostingService accountingSalesPosting;
    @Autowired AccountingInventoryAdjustmentPostingService inventoryAdjustments;
    @Autowired StaffUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("sales-ledger-manager",encoder.encode("a-strong-password-123"),StaffRole.MANAGER));
    }

    @Test void orderCompletesWhenTaxIsNotAssessedButLedgerPostingIsExplicitlyBlocked() throws Exception {
        String revenue=createAccount("4100","Sales revenue","REVENUE");
        String cash=createAccount("1000","Cash on hand","ASSET");
        createMapping("SALES_REVENUE",revenue);
        createMapping("TENDER_CASH",cash);
        CafeOrder order=createOrder(false);
        completePaidOrder(order,new BigDecimal("10.00"));
        mvc.perform(get("/api/v1/staff/orders").with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("COMPLETED"));
        MvcResult postingRows=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings").with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andReturn();
        JsonNode salePosting=sourcePosting(mapper.readTree(postingRows.getResponse().getContentAsString()),"ORDER_SALE");
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED",salePosting.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(salePosting.path("detail").asText().contains("Tax is not assessed"));
        mvc.perform(get("/api/v1/staff/finance/accounting/journals").param("fromDate",today()).param("toDate",today())
            .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void missingMappingBlocksPostingWithoutBlockingOrderAndManagerCanRetryExactlyOnce() throws Exception {
        String revenue=createAccount("4100","Sales revenue","REVENUE");
        String cash=createAccount("1000","Cash on hand","ASSET");
        createMapping("SALES_REVENUE",revenue);
        CafeOrder order=createOrder(true);
        completePaidOrder(order,new BigDecimal("10.00"));
        MvcResult blocked=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings").with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andReturn();
        JsonNode salePosting=sourcePosting(mapper.readTree(blocked.getResponse().getContentAsString()),"ORDER_SALE");
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED",salePosting.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(salePosting.path("detail").asText().contains("TENDER_CASH"));
        String postingId=salePosting.get("id").asText();
        createMapping("TENDER_CASH",cash);
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
            .with(user("sales-ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
            .with(user("sales-ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(get("/api/v1/staff/finance/accounting/journals").param("fromDate",today()).param("toDate",today())
            .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].status").value("POSTED"))
            .andExpect(jsonPath("$[0].lines.length()").value(2));
        mvc.perform(get("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/attempts")
            .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].outcome").value("BLOCKED"))
            .andExpect(jsonPath("$[1].outcome").value("POSTED"));
    }

    @Test void paidSaleAndPartialRefundCreateSeparateBalancedSourceJournals() throws Exception {
        String revenue=createAccount("4100","Sales revenue","REVENUE");
        String refunds=createAccount("4190","Sales refunds","REVENUE");
        String cash=createAccount("1000","Cash on hand","ASSET");
        createMapping("SALES_REVENUE",revenue);
        createMapping("SALES_REFUNDS",refunds);
        createMapping("TENDER_CASH",cash);
        CafeOrder order=createOrder(true);
        completePaidOrder(order,new BigDecimal("10.00"));
        UUID refundRequest=UUID.randomUUID();
        String refundBody="{\"requestId\":\""+refundRequest+"\",\"amount\":4.00,\"method\":\"CASH\",\"reason\":\"Customer returned one item\"}";
        mvc.perform(post("/api/v1/staff/orders/"+order.getPublicId()+"/refunds").with(user("sales-ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(refundBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.refundedAmount").value(4.0));
        mvc.perform(post("/api/v1/staff/orders/"+order.getPublicId()+"/refunds").with(user("sales-ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(refundBody))
            .andExpect(status().isOk());
        MvcResult sourceRows=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings").with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3)).andReturn();
        JsonNode sourcePostingRows=mapper.readTree(sourceRows.getResponse().getContentAsString());
        org.junit.jupiter.api.Assertions.assertEquals("EXCLUDED",sourcePosting(sourcePostingRows,"INVENTORY_COGS").path("status").asText());
        MvcResult journals=mvc.perform(get("/api/v1/staff/finance/accounting/journals").param("fromDate",today()).param("toDate",today())
            .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2)).andReturn();
        JsonNode rows=mapper.readTree(journals.getResponse().getContentAsString());
        java.util.Set<String> sourceTypes=new java.util.HashSet<>();
        rows.forEach(row->sourceTypes.add(row.get("sourceType").asText()));
        org.junit.jupiter.api.Assertions.assertTrue(sourceTypes.contains("ORDER_SALE"));
        org.junit.jupiter.api.Assertions.assertTrue(sourceTypes.contains("ORDER_REFUND"));
    }


    @Test void inventoryJournalUsesOnlyActualValuedStockIssuesAndNeverEstimatedShortageCost() throws Exception {
        String cogs=createAccount("5100","Ingredient COGS","EXPENSE");
        String inventory=createAccount("1200","Inventory asset","ASSET");
        createMapping("INGREDIENT_COGS",cogs);
        createMapping("INVENTORY_ASSET",inventory);
        CafeOrder order=createOrder(true);
        order.markInventoryCostingPartiallyCosted(new BigDecimal("5.75"),"EUR",
            "Actual stock issue EUR 3.50; estimated shortage EUR 2.25 was not deducted.");
        completeOrderEntity(order);
        Ingredient ingredient=ingredients.saveAndFlush(new Ingredient("Accounting coffee","G",null));
        InventoryLocation location=locations.saveAndFlush(new InventoryLocation("Accounting bar",null));
        valuationEvents.saveAndFlush(new InventoryValuationEvent(UUID.randomUUID(),"inventory-sale-issue-fingerprint",
            ingredient,location,"SALE_ISSUE",new BigDecimal("-100"),new BigDecimal("-3.500000000"),
            BigDecimal.ZERO,BigDecimal.ZERO,"EUR","Order "+order.getPublicId(),
            "Actual valued stock issued for completed order","sales-ledger-manager"));

        accountingSalesPosting.postInventoryCosting(order,"sales-ledger-manager");
        MvcResult postings=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].sourceType").value("INVENTORY_COGS"))
            .andExpect(jsonPath("$[0].status").value("POSTED")).andReturn();
        String postingId=mapper.readTree(postings.getResponse().getContentAsString()).get(0).get("id").asText();
        MvcResult journalRows=mvc.perform(get("/api/v1/staff/finance/accounting/journals")
                .param("fromDate",today()).param("toDate",today())
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andReturn();
        JsonNode journal=mapper.readTree(journalRows.getResponse().getContentAsString()).get(0);
        org.junit.jupiter.api.Assertions.assertEquals(0,new BigDecimal("3.50").compareTo(journal.get("lines").get(0).get("debit").decimalValue()));
        org.junit.jupiter.api.Assertions.assertEquals(0,new BigDecimal("3.50").compareTo(journal.get("lines").get(1).get("credit").decimalValue()));
        org.junit.jupiter.api.Assertions.assertNotEquals(0,new BigDecimal("5.75").compareTo(journal.get("lines").get(0).get("debit").decimalValue()));

        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
                .with(user("sales-ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(get("/api/v1/staff/finance/accounting/journals")
                .param("fromDate",today()).param("toDate",today())
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void inventoryCogsPostingBlocksOnMissingMappingAndCanBeRetriedWithoutDuplicateJournal() throws Exception {
        String inventory=createAccount("1200","Inventory asset","ASSET");
        createMapping("INVENTORY_ASSET",inventory);
        CafeOrder order=createOrder(true);
        completeOrderEntity(order);
        Ingredient ingredient=ingredients.saveAndFlush(new Ingredient("Retry coffee","G",null));
        InventoryLocation location=locations.saveAndFlush(new InventoryLocation("Retry bar",null));
        valuationEvents.saveAndFlush(new InventoryValuationEvent(UUID.randomUUID(),"inventory-retry-fingerprint",
            ingredient,location,"SALE_ISSUE",new BigDecimal("-50"),new BigDecimal("-2.000000000"),
            BigDecimal.ZERO,BigDecimal.ZERO,"EUR","Order "+order.getPublicId(),
            "Actual valued stock issued for completed order","sales-ledger-manager"));

        accountingSalesPosting.postInventoryCosting(order,"sales-ledger-manager");
        MvcResult blocked=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("BLOCKED"))
            .andExpect(jsonPath("$[0].detail").value(org.hamcrest.Matchers.containsString("INGREDIENT_COGS"))).andReturn();
        String postingId=mapper.readTree(blocked.getResponse().getContentAsString()).get(0).get("id").asText();
        String cogs=createAccount("5100","Ingredient COGS","EXPENSE");
        createMapping("INGREDIENT_COGS",cogs);
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
                .with(user("sales-ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(get("/api/v1/staff/finance/accounting/journals")
                .param("fromDate",today()).param("toDate",today())
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/attempts")
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].outcome").value("BLOCKED"))
            .andExpect(jsonPath("$[1].outcome").value("POSTED"));
    }


    @Test void receiptWasteCountReductionAndEvidenceBackedGainPostTheirValuedInventoryChanges() throws Exception {
        String inventory=createAccount("1200","Inventory asset","ASSET");
        String receiptClearing=createAccount("2100","Inventory receipt clearing","LIABILITY");
        String shrinkage=createAccount("5200","Inventory shrinkage","EXPENSE");
        String gain=createAccount("4900","Inventory adjustment gain","REVENUE");
        createMapping("INVENTORY_ASSET",inventory);
        createMapping("INVENTORY_RECEIPT_CLEARING",receiptClearing);
        createMapping("INVENTORY_SHRINKAGE",shrinkage);
        createMapping("INVENTORY_ADJUSTMENT_GAIN",gain);
        Ingredient ingredient=ingredients.saveAndFlush(new Ingredient("Valuation beans","G",null));
        InventoryLocation location=locations.saveAndFlush(new InventoryLocation("Valuation store",null));

        UUID receiptId=UUID.randomUUID(),wasteId=UUID.randomUUID(),countId=UUID.randomUUID(),gainId=UUID.randomUUID();
        InventoryValuationEvent receipt=valuationEvents.saveAndFlush(new InventoryValuationEvent(receiptId,"receipt-fp",
            ingredient,location,"RECEIPT_VALUATION",new BigDecimal("1000"),new BigDecimal("25.00"),
            new BigDecimal("1000"),new BigDecimal("25.00"),"EUR","DELIVERY-VAL-01","Priced stock receipt","sales-ledger-manager"));
        InventoryValuationEvent waste=valuationEvents.saveAndFlush(new InventoryValuationEvent(wasteId,"waste-fp",
            ingredient,location,"WASTE",new BigDecimal("-100"),new BigDecimal("-2.50"),
            new BigDecimal("900"),new BigDecimal("22.50"),"EUR","WASTE-VAL-01","Spillage","sales-ledger-manager"));
        InventoryValuationEvent count=valuationEvents.saveAndFlush(new InventoryValuationEvent(countId,"count-fp",
            ingredient,location,"COUNT_ADJUSTMENT",new BigDecimal("-50"),new BigDecimal("-1.00"),
            new BigDecimal("850"),new BigDecimal("21.50"),"EUR","COUNT-VAL-01","Physical count reduction","sales-ledger-manager"));
        InventoryValuationEvent countGain=valuationEvents.saveAndFlush(new InventoryValuationEvent(gainId,"gain-fp",
            ingredient,location,"COUNT_GAIN_VALUATION",new BigDecimal("50"),new BigDecimal("3.00"),
            new BigDecimal("900"),new BigDecimal("24.50"),"EUR","COUNT-GAIN-VAL-01","Evidence-backed found stock","sales-ledger-manager"));

        inventoryAdjustments.postValuationEvent(receipt,"sales-ledger-manager");
        inventoryAdjustments.postValuationEvent(waste,"sales-ledger-manager");
        inventoryAdjustments.postValuationEvent(count,"sales-ledger-manager");
        inventoryAdjustments.postValuationEvent(countGain,"sales-ledger-manager");
        // Replaying the same immutable valuation events must not create additional journals.
        inventoryAdjustments.postValuationEvent(receipt,"sales-ledger-manager");
        inventoryAdjustments.postValuationEvent(waste,"sales-ledger-manager");
        inventoryAdjustments.postValuationEvent(count,"sales-ledger-manager");
        inventoryAdjustments.postValuationEvent(countGain,"sales-ledger-manager");

        MvcResult sourceRows=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4)).andReturn();
        JsonNode sourcePostings=mapper.readTree(sourceRows.getResponse().getContentAsString());
        for(JsonNode row:sourcePostings) {
            org.junit.jupiter.api.Assertions.assertEquals("INVENTORY_ADJUSTMENT",row.path("sourceType").asText());
            org.junit.jupiter.api.Assertions.assertEquals("POSTED",row.path("status").asText());
        }

        MvcResult journalRows=mvc.perform(get("/api/v1/staff/finance/accounting/journals")
                .param("fromDate",today()).param("toDate",today())
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4)).andReturn();
        JsonNode journals=mapper.readTree(journalRows.getResponse().getContentAsString());
        assertJournal(journals,receiptId.toString(),"1200","2100","25.00");
        assertJournal(journals,wasteId.toString(),"5200","1200","2.50");
        assertJournal(journals,countId.toString(),"5200","1200","1.00");
        assertJournal(journals,gainId.toString(),"1200","4900","3.00");
    }

    @Test void inventoryAdjustmentPostingCanBeRetriedAfterItsOffsetMappingIsConfigured() throws Exception {
        String inventory=createAccount("1200","Inventory asset","ASSET");
        createMapping("INVENTORY_ASSET",inventory);
        Ingredient ingredient=ingredients.saveAndFlush(new Ingredient("Retry waste beans","G",null));
        InventoryLocation location=locations.saveAndFlush(new InventoryLocation("Retry waste store",null));
        UUID eventId=UUID.randomUUID();
        InventoryValuationEvent waste=valuationEvents.saveAndFlush(new InventoryValuationEvent(eventId,"retry-waste-fp",
            ingredient,location,"WASTE",new BigDecimal("-25"),new BigDecimal("-1.25"),
            new BigDecimal("975"),new BigDecimal("48.75"),"EUR","WASTE-RETRY-01","Spillage","sales-ledger-manager"));
        inventoryAdjustments.postValuationEvent(waste,"sales-ledger-manager");

        MvcResult blocked=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("BLOCKED")).andReturn();
        String postingId=mapper.readTree(blocked.getResponse().getContentAsString()).get(0).get("id").asText();
        String shrinkage=createAccount("5200","Inventory shrinkage","EXPENSE");
        createMapping("INVENTORY_SHRINKAGE",shrinkage);
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
                .with(user("sales-ledger-manager").roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(get("/api/v1/staff/finance/accounting/journals")
                .param("fromDate",today()).param("toDate",today())
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/attempts")
                .with(user("sales-ledger-manager").roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].outcome").value("BLOCKED"))
            .andExpect(jsonPath("$[1].outcome").value("POSTED"));
    }

    private void assertJournal(JsonNode rows,String sourceReference,String debitCode,String creditCode,String amount) {
        JsonNode journal=null;
        for(JsonNode row:rows) if(sourceReference.equals(row.path("sourceReference").asText())) journal=row;
        org.junit.jupiter.api.Assertions.assertNotNull(journal,"Missing journal for inventory valuation event "+sourceReference);
        org.junit.jupiter.api.Assertions.assertEquals("INVENTORY_ADJUSTMENT",journal.path("sourceType").asText());
        JsonNode debit=journal.path("lines").get(0),credit=journal.path("lines").get(1);
        org.junit.jupiter.api.Assertions.assertEquals(debitCode,debit.path("accountCode").asText());
        org.junit.jupiter.api.Assertions.assertEquals(creditCode,credit.path("accountCode").asText());
        org.junit.jupiter.api.Assertions.assertEquals(0,new BigDecimal(amount).compareTo(debit.path("debit").decimalValue()));
        org.junit.jupiter.api.Assertions.assertEquals(0,new BigDecimal(amount).compareTo(credit.path("credit").decimalValue()));
    }

    private JsonNode sourcePosting(JsonNode rows,String sourceType) {
        for(JsonNode row:rows) if(sourceType.equals(row.path("sourceType").asText())) return row;
        throw new AssertionError("Missing source posting type: "+sourceType);
    }

    private void completeOrderEntity(CafeOrder order) {
        order.transitionTo(OrderStatus.ACCEPTED);
        order.transitionTo(OrderStatus.PREPARING);
        order.transitionTo(OrderStatus.READY);
        order.complete(PaymentMethod.CASH,new BigDecimal("10.00"),true,BigDecimal.ZERO);
        orders.saveAndFlush(order);
    }

    private CafeOrder createOrder(boolean taxAssessed) {
        CafeOrder order=new CafeOrder("TAKEAWAY","Accounting test",new BigDecimal("10.00"));
        order.snapshotSalesCurrency("EUR");
        if(taxAssessed)order.configureTax(true,"VAT",BigDecimal.ZERO,"EXCLUSIVE");
        return orders.saveAndFlush(order);
    }

    private void completePaidOrder(CafeOrder order,BigDecimal amount) throws Exception {
        transition(order,"ACCEPTED");
        transition(order,"PREPARING");
        transition(order,"READY");
        mvc.perform(patch("/api/v1/staff/orders/"+order.getPublicId()+"/status").with(user("sales-ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"COMPLETED\",\"payment\":{\"paid\":true,\"method\":\"CASH\",\"amount\":"+amount+ ",\"tipAmount\":0}}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    private void transition(CafeOrder order,String status) throws Exception {
        mvc.perform(patch("/api/v1/staff/orders/"+order.getPublicId()+"/status").with(user("sales-ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\""+status+"\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(status));
    }

    private String createAccount(String code,String name,String type) throws Exception {
        MvcResult result=mvc.perform(post("/api/v1/staff/finance/accounting/accounts").with(user("sales-ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\""+code+"\",\"name\":\""+name+"\",\"type\":\""+type+"\"}"))
            .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private void createMapping(String key,String accountId) throws Exception {
        String body="{\"mappingKey\":\""+key+"\",\"accountId\":\""+accountId+"\",\"effectiveFrom\":\""+today()+"\",\"reason\":\"Accounting source setup\",\"requestId\":\""+UUID.randomUUID()+"\"}";
        mvc.perform(post("/api/v1/staff/finance/accounting/mappings").with(user("sales-ledger-manager").roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
    }

    private String today() {return LocalDate.now(ZoneOffset.UTC).toString();}
}
