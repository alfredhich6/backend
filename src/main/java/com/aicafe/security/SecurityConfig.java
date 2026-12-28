package com.aicafe.security;

import com.aicafe.staff.StaffUserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService userDetailsService(StaffUserRepository users) {
        return username -> users.findByUsernameIgnoreCase(username)
            .filter(StaffUser -> StaffUser.isActive())
            .map(staffUser -> User.withUsername(staffUser.getUsername())
                .password(staffUser.passwordHashForAuthentication())
                .roles(staffUser.getRole().name())
                .build())
            .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth
            .requestMatchers("/api/v1/system/status", "/api/v1/menu/**", "/api/v1/orders/**",
                "/api/v1/setup/status", "/api/v1/setup/manager", "/api/v1/security/csrf").permitAll()
            .requestMatchers("/api/v1/staff/**").hasRole("MANAGER")
            .anyRequest().authenticated())
            // Keep session-backed login and CSRF protection enabled; setup POST is not CSRF-exempt.
            .formLogin(Customizer.withDefaults())
            .exceptionHandling(ex -> ex.defaultAuthenticationEntryPointFor(
                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                new AntPathRequestMatcher("/api/v1/**")))
            .logout(Customizer.withDefaults());
        return http.build();
    }
}
