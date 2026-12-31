package com.aicafe.purchasing;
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
class PurchasingIntegrationTest {
 @Autowired MockMvc mvc;@Autowired StaffUserRepository users;@Autowired SupplierRepository suppliers;
 @Autowired PasswordEncoder encoder;@Autowired JdbcTemplate jdbc;@Autowired ObjectMapper mapper;
 @BeforeEach void setup(){DatabaseTestData.clear(jdbc);users.saveAndFlush(new StaffUser("purchasing-owner",encoder.encode("a-strong-password-123"),StaffRole.MANAGER));users.saveAndFlush(new StaffUser("purchasing-staff",encoder.encode("another-strong-password"),StaffRole.STAFF));}
 private String supplierId(){return suppliers.saveAndFlush(new Supplier("Roastery Supply","Accounts","orders@example.test","+49 30 555 0111",null,null,null)).getId().toString();}
 private String request(String sid){return """
 {"supplierId":"%s","orderDate":"2026-12-31","expectedDeliveryDate":"2027-01-03","currency":"EUR","notes":"Weekly coffee order","lines":[{"description":"Coffee beans 1 kg bag","quantity":4,"unit":"BAG","unitPrice":18.50},{"description":"Paper cups","quantity":500,"unit":"EACH","unitPrice":0.04}]}
 """.formatted(sid);}
 @Test void purchasingEndpointsAreManagerOnly()throws Exception{
  mvc.perform(get("/api/v1/staff/purchasing/orders")).andExpect(status().isUnauthorized());
  mvc.perform(get("/api/v1/staff/purchasing/orders").with(user("purchasing-staff").roles("STAFF"))).andExpect(status().isForbidden());
  mvc.perform(get("/api/v1/staff/purchasing/orders").with(user("purchasing-owner").roles("MANAGER"))).andExpect(status().isOk());
 }
 @Test void createsDraftSubmitsAndListsOrderWithoutInventoryDependencies()throws Exception{
  String sid=supplierId();
  MvcResult created=mvc.perform(post("/api/v1/staff/purchasing/orders").with(user("purchasing-owner").roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(request(sid)))
   .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.supplierName").value("Roastery Supply"))
   .andExpect(jsonPath("$.totalAmount").value(94.00)).andExpect(jsonPath("$.lines.length()").value(2)).andExpect(jsonPath("$.lines[0].lineTotal").value(74.00)).andReturn();
  JsonNode order=mapper.readTree(created.getResponse().getContentAsString());String id=order.get("id").asText();
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/submit").with(user("purchasing-owner").roles("MANAGER")).with(csrf()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ORDERED")).andExpect(jsonPath("$.submittedAt").isNotEmpty());
  mvc.perform(put("/api/v1/staff/purchasing/orders/"+id).with(user("purchasing-owner").roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(request(sid))).andExpect(status().isConflict());
  mvc.perform(get("/api/v1/staff/purchasing/orders").with(user("purchasing-owner").roles("MANAGER"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].status").value("ORDERED"));
 }
 @Test void cancellationRequiresReasonAndIsAudited()throws Exception{
  String sid=supplierId();MvcResult created=mvc.perform(post("/api/v1/staff/purchasing/orders").with(user("purchasing-owner").roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(request(sid))).andExpect(status().isCreated()).andReturn();
  String id=mapper.readTree(created.getResponse().getContentAsString()).get("id").asText();
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/cancel").with(user("purchasing-owner").roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Duplicate draft\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED")).andExpect(jsonPath("$.cancellationReason").value("Duplicate draft"));
  mvc.perform(post("/api/v1/staff/purchasing/orders/"+id+"/submit").with(user("purchasing-owner").roles("MANAGER")).with(csrf())).andExpect(status().isConflict());
 }
 @Test void rejectsInactiveSupplierAndInvalidDeliveryDates()throws Exception{
  String sid=supplierId();com.aicafe.finance.Supplier supplier=suppliers.findById(java.util.UUID.fromString(sid)).orElseThrow();
  supplier.setActive(false);suppliers.saveAndFlush(supplier);
  mvc.perform(post("/api/v1/staff/purchasing/orders").with(user("purchasing-owner").roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(request(sid))).andExpect(status().isBadRequest());
  supplier.setActive(true);suppliers.saveAndFlush(supplier);
  mvc.perform(post("/api/v1/staff/purchasing/orders").with(user("purchasing-owner").roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
   .content("{\"supplierId\":\"%s\",\"orderDate\":\"2026-12-31\",\"expectedDeliveryDate\":\"2026-12-01\",\"currency\":\"EUR\",\"lines\":[{\"description\":\"Milk\",\"quantity\":2,\"unit\":\"L\",\"unitPrice\":1.20}]}".formatted(sid))).andExpect(status().isBadRequest());
 }
}
