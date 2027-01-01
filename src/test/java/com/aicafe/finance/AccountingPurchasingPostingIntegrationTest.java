package com.aicafe.finance;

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
class AccountingPurchasingPostingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired StaffUserRepository users;
    @Autowired SupplierRepository suppliers;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired LedgerSourcePostingRepository sourcePostings;

    @BeforeEach void setup() {
        DatabaseTestData.clear(jdbc);
        users.saveAndFlush(new StaffUser("purchasing-ledger-manager",encoder.encode("a-strong-password-123"),StaffRole.MANAGER));
    }

    private String manager(){return "purchasing-ledger-manager";}
    private String today(){return LocalDate.now(ZoneOffset.UTC).toString();}

    private String postId(String url,String body) throws Exception {
        MvcResult result=mvc.perform(post(url).with(user(manager()).roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String account(String code,String name,String type) throws Exception {
        return postId("/api/v1/staff/finance/accounting/accounts",
            "{\"code\":\""+code+"\",\"name\":\""+name+"\",\"type\":\""+type+"\"}");
    }

    private void mapping(String key,String accountId) throws Exception {
        mapping(key,accountId,LocalDate.now(ZoneOffset.UTC));
    }

    private void mapping(String key,String accountId,LocalDate effectiveFrom) throws Exception {
        mvc.perform(post("/api/v1/staff/finance/accounting/mappings").with(user(manager()).roles("MANAGER")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"mappingKey\":\""+key+"\",\"accountId\":\""+accountId
                +"\",\"effectiveFrom\":\""+effectiveFrom+"\",\"reason\":\"Supplier payable reconciliation test\",\"requestId\":\""+UUID.randomUUID()+"\"}"))
            .andExpect(status().isCreated());
    }

    private void postedJournal(LocalDate date,String currency,String debitAccount,String creditAccount,String amount) throws Exception {
        String journal=postId("/api/v1/staff/finance/accounting/journals",
            "{\"effectiveDate\":\""+date+"\",\"currency\":\""+currency+"\","
                +"\"description\":\"Payable reconciliation fixture\",\"sourceType\":\"MANUAL\","
                +"\"sourceReference\":\"reconciliation-"+UUID.randomUUID()+"\",\"requestId\":\""+UUID.randomUUID()+"\","
                +"\"lines\":[{\"accountId\":\""+debitAccount+"\",\"description\":\"Clearing\",\"debit\":"+amount+",\"credit\":0},"
                +"{\"accountId\":\""+creditAccount+"\",\"description\":\"Payable control\",\"debit\":0,\"credit\":"+amount+"}]}");
        mvc.perform(post("/api/v1/staff/finance/accounting/journals/"+journal+"/post")
            .with(user(manager()).roles("MANAGER")).with(csrf())).andExpect(status().isOk());
    }

    private String recordedInvoice(String suffix) throws Exception {
        return recordedInvoice(suffix, "0", "NONE");
    }

    private String recordedInvoice(String suffix, String taxAmount, String taxTreatment) throws Exception {
        Supplier supplier=suppliers.saveAndFlush(new Supplier("Ledger Supplier "+suffix,"Accounts",
            suffix+"@example.test","+49 30 555 0411",null,null,null));
        String orderId=postId("/api/v1/staff/purchasing/orders",
            "{\"supplierId\":\""+supplier.getId()+"\",\"orderDate\":\""+today()+"\",\"currency\":\"EUR\","
                +"\"lines\":[{\"description\":\"Coffee beans\",\"quantity\":10,\"unit\":\"KG\",\"unitPrice\":2.50}]}");
        JsonNode order=mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/"+orderId)
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String lineId=order.path("lines").get(0).path("id").asText();
        mvc.perform(post("/api/v1/staff/purchasing/orders/"+orderId+"/submit")
            .with(user(manager()).roles("MANAGER")).with(csrf())).andExpect(status().isOk());
        String receipt="{\"requestKey\":\"ledger-receipt-"+suffix+"\",\"receivedAt\":\""+today()+"T10:00:00Z\","
            +"\"lines\":[{\"purchaseOrderLineId\":\""+lineId+"\",\"quantity\":5}]}";
        mvc.perform(post("/api/v1/staff/purchasing/orders/"+orderId+"/receipts")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(receipt))
            .andExpect(status().isCreated());
        String invoiceId=postId("/api/v1/staff/purchasing/invoices",
            "{\"purchaseOrderId\":\""+orderId+"\",\"invoiceNumber\":\"LEDGER-"+suffix+"\",\"invoiceDate\":\""+today()+"\","
                +"\"taxAmount\":"+taxAmount+",\"taxTreatment\":\""+taxTreatment+"\",\"lines\":[{\"purchaseOrderLineId\":\""+lineId+"\",\"quantity\":5,\"unitPrice\":2.50}]}");
        mvc.perform(post("/api/v1/staff/purchasing/invoices/"+invoiceId+"/record")
            .with(user(manager()).roles("MANAGER")).with(csrf())).andExpect(status().isOk());
        return invoiceId;
    }


    private void seedPostedInvoiceJournal(String invoiceId,String payableAccountId,String clearingAccountId) throws Exception {
        String journalBody="{\"effectiveDate\":\""+today()+"\",\"currency\":\"EUR\","
            + "\"description\":\"Matched supplier invoice fixture\",\"sourceType\":\"MANUAL\","
            + "\"sourceReference\":\""+invoiceId+"\",\"requestId\":\""+UUID.randomUUID()+"\","
            + "\"lines\":[{\"accountId\":\""+clearingAccountId+"\",\"description\":\"Receipt clearing\",\"debit\":12.50,\"credit\":0},"
            + "{\"accountId\":\""+payableAccountId+"\",\"description\":\"Supplier payable\",\"debit\":0,\"credit\":12.50}]}";
        String journalId=postId("/api/v1/staff/finance/accounting/journals",journalBody);
        mvc.perform(post("/api/v1/staff/finance/accounting/journals/"+journalId+"/post")
            .with(user(manager()).roles("MANAGER")).with(csrf())).andExpect(status().isOk());
        LedgerSourcePosting posting=sourcePostings.findBySourceTypeAndSourceReferenceAndEventType(
            "SUPPLIER_INVOICE",invoiceId,"INVOICE").orElseGet(() ->
                new LedgerSourcePosting("SUPPLIER_INVOICE",invoiceId,"INVOICE","EUR","a".repeat(64),manager()));
        posting.markPosted(UUID.fromString(journalId),manager());
        sourcePostings.saveAndFlush(posting);
    }

    @Test void unvaluedSupplierInvoiceIsBlockedInsteadOfCreatingAnUnsupportedLiabilityJournal() throws Exception {
        String invoiceId=recordedInvoice("unvalued");
        MvcResult result=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk()).andReturn();
        JsonNode posting=sourcePosting(mapper.readTree(result.getResponse().getContentAsString()),"SUPPLIER_INVOICE");
        org.junit.jupiter.api.Assertions.assertEquals(invoiceId,posting.path("sourceReference").asText());
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED",posting.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(posting.path("detail").asText().contains("not fully valued"));

        mvc.perform(get("/api/v1/staff/finance/accounting/payables/reconciliation")
            .param("asOfDate",today()).with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies.length()").value(0))
            .andExpect(jsonPath("$.pendingPostings.length()").value(1))
            .andExpect(jsonPath("$.pendingPostings[0].status").value("BLOCKED"))
            .andExpect(jsonPath("$.pendingPostings[0].sourceType").value("SUPPLIER_INVOICE"));
    }

    @Test void supplierPaymentCreatesBalancedPayableAndCashJournalAndRetriesExactlyOnce() throws Exception {
        String invoiceId=recordedInvoice("retry");
        String payable=account("2100","Supplier payable","LIABILITY");
        String clearing=account("2190","Inventory receipt clearing","LIABILITY");
        seedPostedInvoiceJournal(invoiceId,payable,clearing);
        mapping("SUPPLIER_PAYABLE",payable);
        String paymentBody="{\"requestKey\":\"ledger-payment-retry\",\"paymentDate\":\""+today()+"\",\"method\":\"BANK_TRANSFER\","
            +"\"reference\":\"BANK-LEDGER-100\",\"allocations\":[{\"supplierInvoiceId\":\""+invoiceId+"\",\"amount\":5.00}]}";
        MvcResult paymentResult=mvc.perform(post("/api/v1/staff/purchasing/payments")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(paymentBody))
            .andExpect(status().isCreated()).andReturn();
        String paymentId=mapper.readTree(paymentResult.getResponse().getContentAsString()).path("id").asText();

        MvcResult blockedResult=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk()).andReturn();
        JsonNode blocked=sourcePosting(mapper.readTree(blockedResult.getResponse().getContentAsString()),"SUPPLIER_PAYMENT");
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED",blocked.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(blocked.path("detail").asText().contains("SUPPLIER_CASH"));
        String postingId=blocked.path("id").asText();

        String bank=account("1010","Bank","ASSET");
        mapping("SUPPLIER_CASH",bank);
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
            .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
            .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));

        mvc.perform(get("/api/v1/staff/finance/accounting/journals").param("fromDate",today()).param("toDate",today())
            .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].sourceType").value("SUPPLIER_PAYMENT"))
            .andExpect(jsonPath("$[0].sourceReference").value(paymentId))
            .andExpect(jsonPath("$[0].status").value("POSTED"))
            .andExpect(jsonPath("$[0].lines.length()").value(2))
            .andExpect(jsonPath("$[0].lines[0].debit").value(5.00))
            .andExpect(jsonPath("$[0].lines[1].credit").value(5.00));
        mvc.perform(get("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/attempts")
            .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].outcome").value("BLOCKED"))
            .andExpect(jsonPath("$[1].outcome").value("POSTED"));
    }

    @Test void supplierCreditNoteReducesPostedPayableAndRetriesExactlyOnce() throws Exception {
        String invoiceId=recordedInvoice("credit-note");
        String payable=account("2102","Supplier payable credit note","LIABILITY");
        String clearing=account("2191","Inventory receipt clearing credit note","LIABILITY");
        seedPostedInvoiceJournal(invoiceId,payable,clearing);
        mapping("SUPPLIER_PAYABLE",payable);

        JsonNode invoice=mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/invoices/"+invoiceId)
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String invoiceLineId=invoice.path("lines").get(0).path("id").asText();
        String creditId=postId("/api/v1/staff/purchasing/credit-notes",
            "{\"supplierInvoiceId\":\""+invoiceId+"\",\"creditNoteNumber\":\"CN-LEDGER-001\","
                +"\"creditDate\":\""+today()+"\",\"taxCreditAmount\":0,"
                +"\"lines\":[{\"supplierInvoiceLineId\":\""+invoiceLineId+"\",\"creditedQuantity\":2,\"creditAmount\":5.00}]}");

        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/"+creditId+"/record")
            .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RECORDED"));

        MvcResult blockedResult=mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk()).andReturn();
        JsonNode blocked=sourcePosting(mapper.readTree(blockedResult.getResponse().getContentAsString()),"SUPPLIER_CREDIT_NOTE");
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED",blocked.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(blocked.path("detail").asText().contains("SUPPLIER_CREDIT_NOTE_ADJUSTMENT"));

        String adjustment=account("6099","Supplier credit note adjustment","EXPENSE");
        mapping("SUPPLIER_CREDIT_NOTE_ADJUSTMENT",adjustment);
        String postingId=blocked.path("id").asText();
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
            .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        mvc.perform(post("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/retry")
            .with(user(manager()).roles("MANAGER")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));

        mvc.perform(get("/api/v1/staff/finance/accounting/journals").param("fromDate",today()).param("toDate",today())
            .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].sourceType").value("SUPPLIER_CREDIT_NOTE"))
            .andExpect(jsonPath("$[0].sourceReference").value(creditId))
            .andExpect(jsonPath("$[0].lines.length()").value(2))
            .andExpect(jsonPath("$[0].lines[0].debit").value(5.00))
            .andExpect(jsonPath("$[0].lines[1].credit").value(5.00));
        mvc.perform(get("/api/v1/staff/finance/accounting/source-postings/"+postingId+"/attempts")
            .with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].outcome").value("BLOCKED"))
            .andExpect(jsonPath("$[1].outcome").value("POSTED"));

        mvc.perform(get("/api/v1/staff/finance/accounting/payables/reconciliation")
            .param("asOfDate",today()).with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].postedSubledgerBalance").value(7.50))
            .andExpect(jsonPath("$.currencies[0].postedGeneralLedgerBalance").value(7.50))
            .andExpect(jsonPath("$.currencies[0].difference").value(0.00))
            .andExpect(jsonPath("$.currencies[0].status").value("RECONCILED"))
            .andExpect(jsonPath("$.pendingPostings.length()").value(0));
    }

    
    @Test void reconciliationKeepsCurrenciesSeparateAndUsesHistoricalPayableMappingPerJournalDate() throws Exception {
        LocalDate current=LocalDate.now(ZoneOffset.UTC);
        LocalDate next=current.plusDays(1);
        String oldPayable=account("2195","Historical supplier payable","LIABILITY");
        String newPayable=account("2196","Current supplier payable","LIABILITY");
        String clearing=account("2197","Reconciliation clearing","ASSET");
        mapping("SUPPLIER_PAYABLE",oldPayable,current);
        postedJournal(current,"EUR",clearing,oldPayable,"12.50");
        mapping("SUPPLIER_PAYABLE",newPayable,next);
        postedJournal(next,"USD",clearing,newPayable,"7.25");

        mvc.perform(get("/api/v1/staff/finance/accounting/payables/reconciliation")
            .param("asOfDate",next.toString()).with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies.length()").value(2))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].postedSubledgerBalance").value(0.00))
            .andExpect(jsonPath("$.currencies[0].postedGeneralLedgerBalance").value(12.50))
            .andExpect(jsonPath("$.currencies[0].difference").value(-12.50))
            .andExpect(jsonPath("$.currencies[1].currency").value("USD"))
            .andExpect(jsonPath("$.currencies[1].postedSubledgerBalance").value(0.00))
            .andExpect(jsonPath("$.currencies[1].postedGeneralLedgerBalance").value(7.25))
            .andExpect(jsonPath("$.currencies[1].difference").value(-7.25));

        mvc.perform(get("/api/v1/staff/finance/accounting/payables/reconciliation")
            .param("asOfDate",current.toString()).with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies.length()").value(1))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].postedGeneralLedgerBalance").value(12.50));
    }

    @Test void reconciliationReportsUnmappedWhenPostedSupplierLiabilityHasNoPayableMapping() throws Exception {
        String invoiceId=recordedInvoice("unmapped-reconciliation");
        String payable=account("2198","Unmapped supplier payable","LIABILITY");
        String clearing=account("2199","Unmapped receipt clearing","LIABILITY");
        seedPostedInvoiceJournal(invoiceId,payable,clearing);

        mvc.perform(get("/api/v1/staff/finance/accounting/payables/reconciliation")
            .param("asOfDate",today()).with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies.length()").value(1))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].postedSubledgerBalance").value(12.50))
            .andExpect(jsonPath("$.currencies[0].postedGeneralLedgerBalance").doesNotExist())
            .andExpect(jsonPath("$.currencies[0].difference").doesNotExist())
            .andExpect(jsonPath("$.currencies[0].status").value("UNMAPPED"));
    }

    @Test void reconciliationShowsManualPayableJournalAsAnExplicitSubledgerDifference() throws Exception {
        String payable=account("2200","Manual payable control","LIABILITY");
        String clearing=account("2201","Manual payable clearing","ASSET");
        mapping("SUPPLIER_PAYABLE",payable);
        postedJournal(LocalDate.now(ZoneOffset.UTC),"EUR",clearing,payable,"9.00");

        mvc.perform(get("/api/v1/staff/finance/accounting/payables/reconciliation")
            .param("asOfDate",today()).with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currencies.length()").value(1))
            .andExpect(jsonPath("$.currencies[0].currency").value("EUR"))
            .andExpect(jsonPath("$.currencies[0].postedSubledgerBalance").value(0.00))
            .andExpect(jsonPath("$.currencies[0].postedGeneralLedgerBalance").value(9.00))
            .andExpect(jsonPath("$.currencies[0].difference").value(-9.00))
            .andExpect(jsonPath("$.currencies[0].status").value("DIFFERENCE"));
    }

    private record LinkedInvoice(String invoiceId,String ingredientId,String locationId) {}

    private LinkedInvoice recordedInventoryLinkedInvoice(String suffix,String taxAmount,String taxTreatment,
            boolean consumeBeforeInvoice) throws Exception {
        String ingredientId=postId("/api/v1/staff/inventory/ingredients",
            "{\"name\":\"Tax allocation "+suffix+"\",\"baseUnit\":\"KG\"}");
        String locationId=postId("/api/v1/staff/inventory/locations",
            "{\"name\":\"Tax allocation store "+suffix+"\"}");
        Supplier supplier=suppliers.saveAndFlush(new Supplier("Tax allocation supplier "+suffix,"Accounts",
            suffix+"-tax@example.test","+49 30 555 0492",null,null,null));
        String packId=postId("/api/v1/staff/inventory/purchase-packs",
            "{\"ingredientId\":\""+ingredientId+"\",\"supplierId\":\""+supplier.getId()
                +"\",\"packLabel\":\"1 kg bag\",\"packQuantity\":1,\"packUnit\":\"KG\"}");
        String orderId=postId("/api/v1/staff/purchasing/orders",
            "{\"supplierId\":\""+supplier.getId()+"\",\"orderDate\":\""+today()
                +"\",\"currency\":\"EUR\",\"lines\":[{\"description\":\"Coffee beans\","
                +"\"quantity\":10,\"unit\":\"KG\",\"unitPrice\":2.50}]}");
        JsonNode order=mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/"+orderId)
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        String orderLineId=order.path("lines").get(0).path("id").asText();
        mvc.perform(put("/api/v1/staff/purchasing/orders/"+orderId+"/lines/"+orderLineId+"/inventory-mapping")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"purchasePackId\":\""+packId+"\",\"locationId\":\""+locationId+"\"}"))
            .andExpect(status().isOk());
        mvc.perform(post("/api/v1/staff/purchasing/orders/"+orderId+"/submit")
            .with(user(manager()).roles("MANAGER")).with(csrf())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/staff/purchasing/orders/"+orderId+"/receipts")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"requestKey\":\"tax-allocation-"+suffix+"\",\"receivedAt\":\""+today()
                +"T10:00:00Z\",\"lines\":[{\"purchaseOrderLineId\":\""+orderLineId
                +"\",\"quantity\":5,\"actualUnitPrice\":2.50}]}"))
            .andExpect(status().isCreated());
        if(consumeBeforeInvoice) {
            mvc.perform(post("/api/v1/staff/inventory/waste").with(user(manager()).roles("MANAGER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\""+UUID.randomUUID()
                    +"\",\"ingredientId\":\""+ingredientId+"\",\"locationId\":\""+locationId
                    +"\",\"quantityBase\":1,\"reason\":\"Test consumption before supplier invoice tax recognition\"}"))
                .andExpect(status().isCreated());
        }
        String invoiceId=postId("/api/v1/staff/purchasing/invoices",
            "{\"purchaseOrderId\":\""+orderId+"\",\"invoiceNumber\":\"TAX-ALLOC-"+suffix+"\","
                +"\"invoiceDate\":\""+today()+"\",\"taxAmount\":"+taxAmount
                +",\"taxTreatment\":\""+taxTreatment+"\",\"lines\":[{\"purchaseOrderLineId\":\""
                +orderLineId+"\",\"quantity\":5,\"unitPrice\":2.50}]}");
        mvc.perform(post("/api/v1/staff/purchasing/invoices/"+invoiceId+"/record")
            .with(user(manager()).roles("MANAGER")).with(csrf())).andExpect(status().isOk());
        return new LinkedInvoice(invoiceId,ingredientId,locationId);
    }

    private JsonNode sourcePosting(JsonNode rows,String sourceType) {
        for(JsonNode row:rows)if(sourceType.equals(row.path("sourceType").asText()))return row;
        throw new AssertionError("Missing source posting "+sourceType);
    }

    @Test
    void recoverableSupplierInvoiceTaxAndCreditNoteReverseSeparateInputTaxAsset() throws Exception {
        String inventoryAsset=account("1210","Tax test inventory asset","ASSET");
        String receiptClearing=account("2190","Tax test receipt clearing","LIABILITY");
        String payable=account("2105","Tax test supplier payable","LIABILITY");
        String recoverableTax=account("1410","Tax test recoverable purchase tax","ASSET");
        String creditAdjustment=account("6095","Tax test supplier credit adjustment","EXPENSE");
        mapping("INVENTORY_ASSET",inventoryAsset);
        mapping("INVENTORY_RECEIPT_CLEARING",receiptClearing);
        mapping("SUPPLIER_PAYABLE",payable);
        mapping("PURCHASE_TAX_RECOVERABLE",recoverableTax);
        mapping("SUPPLIER_CREDIT_NOTE_ADJUSTMENT",creditAdjustment);

        String ingredientId=postId("/api/v1/staff/inventory/ingredients",
            "{\"name\":\"Tax test coffee\",\"baseUnit\":\"KG\"}");
        String locationId=postId("/api/v1/staff/inventory/locations","{\"name\":\"Tax test store\"}");
        Supplier supplier=suppliers.saveAndFlush(new Supplier("Tax Treatment Supplier","Accounts",
            "tax-treatment@example.test","+49 30 555 0491",null,null,null));
        String packId=postId("/api/v1/staff/inventory/purchase-packs",
            "{\"ingredientId\":\""+ingredientId+"\",\"supplierId\":\""+supplier.getId()
                +"\",\"packLabel\":\"1 kg bag\",\"packQuantity\":1,\"packUnit\":\"KG\"}");
        String orderId=postId("/api/v1/staff/purchasing/orders",
            "{\"supplierId\":\""+supplier.getId()+"\",\"orderDate\":\""+today()
                +"\",\"currency\":\"EUR\",\"lines\":[{\"description\":\"Coffee beans\","
                +"\"quantity\":10,\"unit\":\"KG\",\"unitPrice\":2.50}]}");
        JsonNode order=mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/"+orderId)
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        String orderLineId=order.path("lines").get(0).path("id").asText();
        mvc.perform(put("/api/v1/staff/purchasing/orders/"+orderId+"/lines/"+orderLineId+"/inventory-mapping")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"purchasePackId\":\""+packId+"\",\"locationId\":\""+locationId+"\"}"))
            .andExpect(status().isOk());
        mvc.perform(post("/api/v1/staff/purchasing/orders/"+orderId+"/submit")
            .with(user(manager()).roles("MANAGER")).with(csrf())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/staff/purchasing/orders/"+orderId+"/receipts")
            .with(user(manager()).roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"requestKey\":\"tax-treatment-receipt-01\",\"receivedAt\":\""+today()
                +"T10:00:00Z\",\"lines\":[{\"purchaseOrderLineId\":\""+orderLineId
                +"\",\"quantity\":5,\"actualUnitPrice\":2.50}]}"))
            .andExpect(status().isCreated());

        String invoiceId=postId("/api/v1/staff/purchasing/invoices",
            "{\"purchaseOrderId\":\""+orderId+"\",\"invoiceNumber\":\"TAX-INV-01\","
                +"\"invoiceDate\":\""+today()+"\",\"taxAmount\":5.00,\"taxTreatment\":\"RECOVERABLE\","
                +"\"lines\":[{\"purchaseOrderLineId\":\""+orderLineId+"\",\"quantity\":5,\"unitPrice\":2.50}]}");
        mvc.perform(post("/api/v1/staff/purchasing/invoices/"+invoiceId+"/record")
            .with(user(manager()).roles("MANAGER")).with(csrf())).andExpect(status().isOk());

        JsonNode invoice=mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/invoices/"+invoiceId)
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        org.junit.jupiter.api.Assertions.assertEquals("RECOVERABLE",invoice.path("taxTreatment").asText());
        String invoiceLineId=invoice.path("lines").get(0).path("id").asText();
        String creditNoteId=postId("/api/v1/staff/purchasing/credit-notes",
            "{\"supplierInvoiceId\":\""+invoiceId+"\",\"creditNoteNumber\":\"TAX-CN-01\","
                +"\"creditDate\":\""+today()+"\",\"taxCreditAmount\":1.00,"
                +"\"lines\":[{\"supplierInvoiceLineId\":\""+invoiceLineId
                +"\",\"creditedQuantity\":1,\"creditAmount\":2.50}]}");
        mvc.perform(post("/api/v1/staff/purchasing/credit-notes/"+creditNoteId+"/record")
            .with(user(manager()).roles("MANAGER")).with(csrf())).andExpect(status().isOk());

        JsonNode journals=mapper.readTree(mvc.perform(get("/api/v1/staff/finance/accounting/journals")
            .param("fromDate",today()).param("toDate",today()).with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode invoiceJournal=null,creditJournal=null;
        for(JsonNode journal:journals) {
            if("SUPPLIER_INVOICE".equals(journal.path("sourceType").asText())
                    &&invoiceId.equals(journal.path("sourceReference").asText())) invoiceJournal=journal;
            if("SUPPLIER_CREDIT_NOTE".equals(journal.path("sourceType").asText())
                    &&creditNoteId.equals(journal.path("sourceReference").asText())) creditJournal=journal;
        }
        org.junit.jupiter.api.Assertions.assertNotNull(invoiceJournal,"Recoverable-tax invoice journal must post");
        org.junit.jupiter.api.Assertions.assertNotNull(creditJournal,"Recoverable-tax credit note journal must post");
        org.junit.jupiter.api.Assertions.assertEquals(3,invoiceJournal.path("lines").size());
        org.junit.jupiter.api.Assertions.assertEquals(3,creditJournal.path("lines").size());
        org.junit.jupiter.api.Assertions.assertTrue(findLine(invoiceJournal,"1410").path("debit").decimalValue()
            .compareTo(new java.math.BigDecimal("5.00"))==0);
        org.junit.jupiter.api.Assertions.assertTrue(findLine(invoiceJournal,"2105").path("credit").decimalValue()
            .compareTo(new java.math.BigDecimal("17.50"))==0);
        org.junit.jupiter.api.Assertions.assertTrue(findLine(creditJournal,"1410").path("credit").decimalValue()
            .compareTo(new java.math.BigDecimal("1.00"))==0);
        org.junit.jupiter.api.Assertions.assertTrue(findLine(creditJournal,"2105").path("debit").decimalValue()
            .compareTo(new java.math.BigDecimal("3.50"))==0);
    }

    private JsonNode findLine(JsonNode journal,String accountCode) {
        for(JsonNode line:journal.path("lines"))
            if(accountCode.equals(line.path("accountCode").asText())) return line;
        throw new AssertionError("Missing journal line for account "+accountCode);
    }

    @Test
    void nonRecoverableSupplierInvoiceTaxIsCapitalizedWhenReceiptStockHasNotBeenConsumed() throws Exception {
        String inventoryAsset=account("1210","Tax allocation inventory asset","ASSET");
        String receiptClearing=account("2190","Tax allocation receipt clearing","LIABILITY");
        String payable=account("2105","Tax allocation supplier payable","LIABILITY");
        mapping("INVENTORY_ASSET",inventoryAsset);
        mapping("INVENTORY_RECEIPT_CLEARING",receiptClearing);
        mapping("SUPPLIER_PAYABLE",payable);

        LinkedInvoice fixture=recordedInventoryLinkedInvoice("remaining-stock","5.00","NON_RECOVERABLE",false);
        JsonNode result=mapper.readTree(mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        JsonNode posting=sourcePosting(result,"SUPPLIER_INVOICE");
        org.junit.jupiter.api.Assertions.assertEquals(fixture.invoiceId(),posting.path("sourceReference").asText());
        org.junit.jupiter.api.Assertions.assertEquals("POSTED",posting.path("status").asText());

        JsonNode journals=mapper.readTree(mvc.perform(get("/api/v1/staff/finance/accounting/journals")
            .param("fromDate",today()).param("toDate",today()).with(user(manager()).roles("MANAGER")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode invoiceJournal=null;
        for(JsonNode journal:journals)
            if("SUPPLIER_INVOICE".equals(journal.path("sourceType").asText())
                    &&fixture.invoiceId().equals(journal.path("sourceReference").asText())) invoiceJournal=journal;
        org.junit.jupiter.api.Assertions.assertNotNull(invoiceJournal,"Non-recoverable tax invoice journal must post");
        org.junit.jupiter.api.Assertions.assertEquals(3,invoiceJournal.path("lines").size());
        org.junit.jupiter.api.Assertions.assertEquals(0,findLine(invoiceJournal,"1210").path("debit").decimalValue()
            .compareTo(new java.math.BigDecimal("5.00")));
        org.junit.jupiter.api.Assertions.assertEquals(0,findLine(invoiceJournal,"2105").path("credit").decimalValue()
            .compareTo(new java.math.BigDecimal("17.50")));
        UUID ingredientUuid=UUID.fromString(fixture.ingredientId());
        UUID locationUuid=UUID.fromString(fixture.locationId());
        byte[] ingredientKey=java.nio.ByteBuffer.allocate(16).putLong(ingredientUuid.getMostSignificantBits())
            .putLong(ingredientUuid.getLeastSignificantBits()).array();
        byte[] locationKey=java.nio.ByteBuffer.allocate(16).putLong(locationUuid.getMostSignificantBits())
            .putLong(locationUuid.getLeastSignificantBits()).array();
        java.math.BigDecimal inventoryValue=jdbc.queryForObject(
            "select inventory_value from inventory_valuation_balances where ingredient_id=? and location_id=?",
            java.math.BigDecimal.class,ingredientKey,locationKey);
        org.junit.jupiter.api.Assertions.assertEquals(0,new java.math.BigDecimal("17.500000000").compareTo(inventoryValue));
        Integer adjustments=jdbc.queryForObject(
            "select count(*) from inventory_valuation_events where event_type='SUPPLIER_INVOICE_TAX_ADJUSTMENT'",
            Integer.class);
        org.junit.jupiter.api.Assertions.assertEquals(1,adjustments);
    }

    @Test
    void nonRecoverableSupplierInvoiceTaxStaysBlockedAfterStockWasConsumed() throws Exception {
        String inventoryAsset=account("1210","Consumed stock inventory asset","ASSET");
        String receiptClearing=account("2190","Consumed stock receipt clearing","LIABILITY");
        String payable=account("2105","Consumed stock supplier payable","LIABILITY");
        String shrinkage=account("6090","Consumed stock shrinkage","EXPENSE");
        mapping("INVENTORY_ASSET",inventoryAsset);
        mapping("INVENTORY_RECEIPT_CLEARING",receiptClearing);
        mapping("SUPPLIER_PAYABLE",payable);
        mapping("INVENTORY_SHRINKAGE",shrinkage);

        LinkedInvoice fixture=recordedInventoryLinkedInvoice("consumed-stock","5.00","NON_RECOVERABLE",true);
        JsonNode result=mapper.readTree(mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        JsonNode posting=sourcePosting(result,"SUPPLIER_INVOICE");
        org.junit.jupiter.api.Assertions.assertEquals(fixture.invoiceId(),posting.path("sourceReference").asText());
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED",posting.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(posting.path("detail").asText()
            .contains("Stock linked to this receipt has had an issue"));
        Integer adjustments=jdbc.queryForObject(
            "select count(*) from inventory_valuation_events where event_type='SUPPLIER_INVOICE_TAX_ADJUSTMENT'",
            Integer.class);
        org.junit.jupiter.api.Assertions.assertEquals(0,adjustments);
    }

    @Test
    void nonRecoverableSupplierInvoiceTaxRemainsBlockedWhenReceiptIsNotValued() throws Exception {
        String invoiceId=recordedInvoice("nonrecoverable-unvalued","2.50","NON_RECOVERABLE");
        JsonNode result=mapper.readTree(mvc.perform(get("/api/v1/staff/finance/accounting/source-postings")
            .with(user(manager()).roles("MANAGER"))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        JsonNode posting=sourcePosting(result,"SUPPLIER_INVOICE");
        org.junit.jupiter.api.Assertions.assertEquals(invoiceId,posting.path("sourceReference").asText());
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED",posting.path("status").asText());
        org.junit.jupiter.api.Assertions.assertTrue(posting.path("detail").asText()
            .contains("not fully valued in Inventory"));
    }
}
