package com.aicafe.security;

import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import java.util.Arrays;

@Configuration
public class SecurityConfig {
    @Bean
    CorsConfigurationSource corsConfigurationSource(
        @Value("${app.cors.allowed-origins:http://localhost:5173}") String allowedOrigins) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(Arrays.stream(allowedOrigins.split(","))
            .map(String::trim).filter(origin -> !origin.isEmpty()).toList());
        cors.setAllowedMethods(java.util.List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(java.util.List.of("Accept", "Content-Type", "Authorization", "X-CSRF-TOKEN"));
        cors.setAllowCredentials(true);
        cors.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        source.registerCorsConfiguration("/login", cors);
        source.registerCorsConfiguration("/logout", cors);
        return source;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService userDetailsService(StaffUserRepository users) {
        return username -> users.findByUsernameIgnoreCase(username)
            .filter(staffUser -> staffUser.isActive())
            .map(staffUser -> User.withUsername(staffUser.getUsername())
                .password(staffUser.passwordHashForAuthentication())
                .roles(staffUser.getRole().name())
                .build())
            .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, StaffUserRepository users, ObjectProvider<TrustedTerminalService> terminalServiceProvider) throws Exception {
        http.cors(Customizer.withDefaults())
            .authorizeHttpRequests(auth -> auth
            .requestMatchers("/api/v1/system/status", "/api/v1/system/profile", "/api/v1/menu/**", "/api/v1/orders/**", "/api/v1/tables/available",
                "/api/v1/setup/status", "/api/v1/setup/manager", "/api/v1/security/csrf").permitAll()
            // Current terminal status and logout are available to active STAFF and MANAGER accounts.
            .requestMatchers("/api/v1/staff/terminals/current", "/api/v1/staff/terminals/logout").access((authentication, context) -> {
                Authentication current = authentication.get();
                boolean staff = current != null && current.isAuthenticated()
                    && users.findByUsernameIgnoreCase(current.getName())
                        .filter(user -> user.isActive()
                            && (user.getRole() == StaffRole.STAFF || user.getRole() == StaffRole.MANAGER))
                        .isPresent();
                return new AuthorizationDecision(staff);
            })
            // Order operations are available to active STAFF and MANAGER accounts. Check the
            // database on every request so an old session cannot retain access after deactivation.
            .requestMatchers("/api/v1/staff/orders", "/api/v1/staff/orders/**").access((authentication, context) -> {
                Authentication current = authentication.get();
                boolean staff = current != null && current.isAuthenticated()
                    && users.findByUsernameIgnoreCase(current.getName())
                        .filter(user -> user.isActive()
                            && (user.getRole() == StaffRole.STAFF || user.getRole() == StaffRole.MANAGER))
                        .isPresent();
                return new AuthorizationDecision(staff);
            })
            // Dashboard metrics are available to active STAFF and MANAGER accounts.
            .requestMatchers("/api/v1/staff/dashboard").access((authentication, context) -> {
                Authentication current = authentication.get();
                boolean staff = current != null && current.isAuthenticated()
                    && users.findByUsernameIgnoreCase(current.getName())
                        .filter(user -> user.isActive()
                            && (user.getRole() == StaffRole.STAFF || user.getRole() == StaffRole.MANAGER))
                        .isPresent();
                return new AuthorizationDecision(staff);
            })
            // Floor operations are available to active STAFF and MANAGER accounts.
            .requestMatchers("/api/v1/staff/tables", "/api/v1/staff/tables/**").access((authentication, context) -> {
                Authentication current = authentication.get();
                boolean staff = current != null && current.isAuthenticated()
                    && users.findByUsernameIgnoreCase(current.getName())
                        .filter(user -> user.isActive()
                            && (user.getRole() == StaffRole.STAFF || user.getRole() == StaffRole.MANAGER))
                        .isPresent();
                return new AuthorizationDecision(staff);
            })
            // All remaining staff endpoints are Manager-only, with live role/active checks.
            .requestMatchers("/api/v1/staff/**").access((authentication, context) -> {
                Authentication current = authentication.get();
                boolean manager = current != null && current.isAuthenticated()
                    && users.findByUsernameIgnoreCase(current.getName())
                        .filter(staffUser -> staffUser.isActive() && staffUser.getRole() == StaffRole.MANAGER)
                        .isPresent();
                return new AuthorizationDecision(manager);
            })
            .anyRequest().authenticated())
            .formLogin(Customizer.withDefaults())
            .exceptionHandling(ex -> ex.defaultAuthenticationEntryPointFor(
                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                new AntPathRequestMatcher("/api/v1/**")))
            .logout(Customizer.withDefaults());
        // WebMvcTest slices may intentionally omit the persistence-backed terminal service.
        // In the full application it is present and the filter is always installed.
        TrustedTerminalService terminalService = terminalServiceProvider.getIfAvailable();
        if (terminalService != null) {
            // A present but invalid terminal cookie must fail closed instead of falling back to JSESSIONID.
            http.addFilterBefore(new TrustedTerminalAuthenticationFilter(terminalService), AnonymousAuthenticationFilter.class);
        }
        return http.build();
    }
}
