package com.aicafe.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
@SpringBootTest @AutoConfigureMockMvc
class StaffAdministrationIntegrationTest {
 @DynamicPropertySource static void database(DynamicPropertyRegistry r){
  r.add("spring.datasource.url",()->System.getenv().getOrDefault("TEST_DATABASE_URL","jdbc:postgresql://localhost:5432/aicafe_test"));
  r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DATABASE_USERNAME","cafe_test"));
  r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","cafe_test"));
 }
 @Autowired MockMvc mvc; @Autowired StaffUserRepository users; @Autowired PasswordEncoder encoder; @Autowired JdbcTemplate jdbc;
 @BeforeEach void clean(){jdbc.execute("DELETE FROM cafe_setup_state");jdbc.execute("TRUNCATE TABLE staff_users");}
 @Test void anonymousCannotReadStaffList() throws Exception {mvc.perform(get("/api/v1/staff/users")).andExpect(status().isUnauthorized());}
 @Test void staffRoleCannotManageAccounts() throws Exception {mvc.perform(get("/api/v1/staff/users").with(user("barista").roles("STAFF"))).andExpect(status().isForbidden());}
 @Test void managerCanCreateListAndDeactivateStaffWithoutExposingHash() throws Exception {
  users.saveAndFlush(new StaffUser("owner",encoder.encode("a-strong-password-123"),StaffRole.MANAGER));
  String response=mvc.perform(post("/api/v1/staff/users").with(user("owner").roles("MANAGER")).with(csrf())
   .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"Barista_1\",\"password\":\"another-strong-password\",\"role\":\"STAFF\"}"))
   .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("barista_1"))
   .andExpect(jsonPath("$.role").value("STAFF")).andExpect(jsonPath("$.passwordHash").doesNotExist())
   .andReturn().getResponse().getContentAsString();
  UUID id=UUID.fromString(com.fasterxml.jackson.databind.json.JsonMapper.builder().build().readTree(response).get("id").asText());
  mvc.perform(get("/api/v1/staff/users").with(user("owner").roles("MANAGER"))).andExpect(status().isOk())
   .andExpect(jsonPath("$[?(@.username == 'barista_1')]").isNotEmpty());
  mvc.perform(patch("/api/v1/staff/users/"+id+"/active").with(user("owner").roles("MANAGER")).with(csrf())
   .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
  assertThat(users.findById(id).orElseThrow().isActive()).isFalse();
  mvc.perform(get("/api/v1/staff/users").with(user("barista_1").roles("MANAGER")))
   .andExpect(status().isForbidden());
 }
 @Test void managerCannotDeactivateOwnAccountOrLastManager() throws Exception {
  StaffUser owner=users.saveAndFlush(new StaffUser("owner",encoder.encode("a-strong-password-123"),StaffRole.MANAGER));
  mvc.perform(patch("/api/v1/staff/users/"+owner.getId()+"/active").with(user("owner").roles("MANAGER")).with(csrf())
   .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}")).andExpect(status().isConflict());
  mvc.perform(patch("/api/v1/staff/users/"+owner.getId()+"/role").with(user("owner").roles("MANAGER")).with(csrf())
   .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"STAFF\"}")).andExpect(status().isConflict());
 }
 @Test void duplicateUsernameIsRejectedCaseInsensitively() throws Exception {
  users.saveAndFlush(new StaffUser("owner",encoder.encode("a-strong-password-123"),StaffRole.MANAGER));
  users.saveAndFlush(new StaffUser("barista",encoder.encode("a-strong-password-123"),StaffRole.STAFF));
  mvc.perform(post("/api/v1/staff/users").with(user("owner").roles("MANAGER")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
   .content("{\"username\":\"BARISTA\",\"password\":\"another-strong-password\",\"role\":\"STAFF\"}"))
   .andExpect(status().isConflict());
 }
}