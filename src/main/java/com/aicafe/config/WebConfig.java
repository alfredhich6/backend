package com.aicafe.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    @Value("${app.cors.allowed-origins:http://localhost:5173}")
    private String allowedOrigins;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        addCredentialedCors(registry.addMapping("/api/**"));
        // Spring Security's form-login endpoints live outside the versioned API path.
        addCredentialedCors(registry.addMapping("/login"));
        addCredentialedCors(registry.addMapping("/logout"));
    }

    private void addCredentialedCors(org.springframework.web.servlet.config.annotation.CorsRegistration registration) {
        registration
            .allowedOrigins(allowedOrigins.split(","))
            .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
            .allowedHeaders("Accept", "Content-Type", "Authorization", "X-CSRF-TOKEN")
            .allowCredentials(true)
            .maxAge(3600);
    }
}
