package com.aicafe.purchasing;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import java.time.Instant;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.aicafe.DatabaseTestData;
import com.aicafe.finance.Supplier;
import com.aicafe.finance.SupplierRepository;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUser;
import com.aicafe.staff.StaffUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

@SpringBootTest @AutoConfigureMockMvc
class PurchasingReceivingIntegrationTest {
 @Autowired MockMvc mvc; @Autowired StaffUserRepository users; @Autowired SupplierRepository suppliers;
 @Autowired PasswordEncoder encoder; @Autowired JdbcTemplate jdbc; @Autowired ObjectMapper mapper;
 @BeforeEach void setup(){
  DatabaseTestData.clear(jdbc);
  users.saveAndFlush(new StaffUser("receiving-manager",encoder.encode("a-strong-password-123"),StaffRole.MANAGER));
 }
 private String manager(){return "receiving-manager";}
 private String orderBody(String supplierId){
  return "{\"supplierId\":\""+supplierId+"\",\"orderDate\":\"2026-12-31\",\"expectedDeliveryDate\":\"2027-01-03\",\"currency\":\"EUR\",\"lines\":[{\"description\":\"Coffee beans\",\"quantity\":4,\"unit\":\"KG\",\"unitPrice\":18.50}]}";
 }
 private String createSubmittedOrder() throws Exception {
  String supplierId=suppliers.saveAndFlush(new Supplier("Receiving Roastery","Accounts","receive@example.test","+49 30 555 0112",null,null,null)).getId().toString();
  MvcResult created=mvc.perform(post("/api/v1/staff/purchasing/orders").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(orderBody(supplierId)))
    .andExpect(status().isCreated()).andReturn();
  String id=mapper.readTree(created.getResponse().getContentAsString()).get("id").asText();
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/submit").with(user(manager()).roles("MANAGER")).with(csrf()))
    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ORDERED"));
  return id;
 }
 private String receiptBody(String key,String lineId,String quantity) {
  return "{\"requestKey\":\""+key+"\",\"receivedAt\":\""+Instant.now().minusSeconds(60)+"\",\"reference\":\"Delivery note DN-100\",\"notes\":\"Boxes checked\",\"lines\":[{\"purchaseOrderLineId\":\""+lineId+"\",\"quantity\":"+quantity+"}]}";
 }
 @Test void recordsPartialAndFinalDeliveryWithOutstandingQuantitiesAndHistory() throws Exception {
  String id=createSubmittedOrder();
  JsonNode order=mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/"+id).with(user(manager()).roles("MANAGER")))
    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  String lineId=order.get("lines").get(0).get("id").asText();
  String partialBody=receiptBody("receipt-key-0001",lineId,"1.5");
  MvcResult partial=mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(partialBody))
    .andExpect(status().isCreated()).andExpect(jsonPath("$.lines[0].receivedQuantity").value(1.5)).andReturn();
  String receiptId=mapper.readTree(partial.getResponse().getContentAsString()).get("id").asText();
  mvc.perform(get("/api/v1/staff/purchasing/orders/"+id).with(user(manager()).roles("MANAGER")))
    .andExpect(status().isOk()).andExpect(jsonPath("$.receivingStatus").value("PARTIALLY_RECEIVED"))
    .andExpect(jsonPath("$.lines[0].receivedQuantity").value(1.5)).andExpect(jsonPath("$.lines[0].outstandingQuantity").value(2.5));
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(partialBody))
    .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(receiptId));
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(receiptBody("receipt-key-0002",lineId,"2.5")))
    .andExpect(status().isCreated());
  mvc.perform(get("/api/v1/staff/purchasing/orders/"+id).with(user(manager()).roles("MANAGER")))
    .andExpect(status().isOk()).andExpect(jsonPath("$.receivingStatus").value("RECEIVED"))
    .andExpect(jsonPath("$.lines[0].receivedQuantity").value(4)).andExpect(jsonPath("$.lines[0].outstandingQuantity").value(0));
  mvc.perform(get("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user(manager()).roles("MANAGER")))
    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
 }
 @Test void rejectsOverReceivingAndNonManagerAccess() throws Exception {
  String id=createSubmittedOrder();
  JsonNode order=mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/"+id).with(user(manager()).roles("MANAGER")))
    .andReturn().getResponse().getContentAsString());
  String lineId=order.get("lines").get(0).get("id").asText();
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(receiptBody("receipt-key-0003",lineId,"4.000001")))
    .andExpect(status().isConflict());
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user("ordinary-staff").roles("STAFF")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(receiptBody("receipt-key-0004",lineId,"1")))
    .andExpect(status().isForbidden());
 }
 @Test void rejectsReusingIdempotencyKeyWithDifferentPayload() throws Exception {
  String id=createSubmittedOrder();
  JsonNode order=mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/"+id).with(user(manager()).roles("MANAGER")))
    .andReturn().getResponse().getContentAsString());
  String lineId=order.get("lines").get(0).get("id").asText();
  String originalPayload=receiptBody("receipt-key-0005",lineId,"1");
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(originalPayload)).andExpect(status().isCreated());
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(originalPayload)).andExpect(status().isCreated());
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(receiptBody("receipt-key-0005",lineId,"2"))).andExpect(status().isConflict());
 }
 @Test void cannotCancelAnOrderAfterAReceiptHasBeenRecorded() throws Exception {
  String id=createSubmittedOrder();
  JsonNode order=mapper.readTree(mvc.perform(get("/api/v1/staff/purchasing/orders/"+id).with(user(manager()).roles("MANAGER")))
    .andReturn().getResponse().getContentAsString());
  String lineId=order.get("lines").get(0).get("id").asText();
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/receipts").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content(receiptBody("receipt-key-0006",lineId,"1")))
    .andExpect(status().isCreated());
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/cancel").with(user(manager()).roles("MANAGER")).with(csrf())
    .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Delivery already received\"}"))
    .andExpect(status().isConflict());
 }
}
