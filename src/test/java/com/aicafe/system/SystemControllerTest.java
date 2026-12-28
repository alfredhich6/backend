package com.aicafe.system;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import com.aicafe.staff.StaffUserRepository;
import com.aicafe.security.SecurityConfig;
import org.springframework.context.annotation.Import;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@WebMvcTest(SystemController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(SecurityConfig.class)
class SystemControllerTest {
 @Autowired MockMvc mvc;
 @MockBean StaffUserRepository staffUsers;
 @Test void exposesApiStatus() throws Exception {
  mvc.perform(get("/api/v1/system/status"))
   .andExpect(status().isOk())
   .andExpect(jsonPath("$.status").value("ok"))
   .andExpect(jsonPath("$.service").value("ai-cafe-api"))
   .andExpect(jsonPath("$.timestamp").exists());
 }
}