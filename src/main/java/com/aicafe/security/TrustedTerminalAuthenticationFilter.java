package com.aicafe.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

public class TrustedTerminalAuthenticationFilter extends OncePerRequestFilter {
    public static final String COOKIE_NAME = "AICAFE_TERMINAL";
    private final TrustedTerminalService terminals;

    public TrustedTerminalAuthenticationFilter(TrustedTerminalService terminals) {
        this.terminals = terminals;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getRequestURI().startsWith(request.getContextPath() + "/api/v1/staff/")) {
            Cookie[] cookies = request.getCookies();
            String token = cookies == null ? null : Arrays.stream(cookies)
                .filter(c -> COOKIE_NAME.equals(c.getName())).map(Cookie::getValue).findFirst().orElse(null);
            if (token != null) {
                var assigned = terminals.authenticate(token);
                if (assigned.isEmpty()) {
                    SecurityContextHolder.clearContext();
                    response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE_NAME, "")
                        .httpOnly(true).secure(request.isSecure()).sameSite("Lax").path("/api/v1/staff")
                        .maxAge(Duration.ZERO).build().toString());
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    return;
                }
                var user = assigned.get();
                var authentication = new UsernamePasswordAuthenticationToken(user.getUsername(), null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(authentication);
                SecurityContextHolder.setContext(context);
            }
        }
        chain.doFilter(request, response);
    }
}