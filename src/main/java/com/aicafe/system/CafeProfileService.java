package com.aicafe.system;

import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CafeProfileService {
    private final JdbcTemplate jdbc;

    public CafeProfileService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(readOnly = true)
    public CafeProfile profile() {
        return jdbc.queryForObject("""
            SELECT display_name, tagline, contact_email, contact_phone, address,
                   allow_customer_orders, updated_at
            FROM cafe_profile WHERE id = 1
            """, (rs, row) -> new CafeProfile(
                rs.getString("display_name"), rs.getString("tagline"),
                rs.getString("contact_email"), rs.getString("contact_phone"),
                rs.getString("address"), rs.getBoolean("allow_customer_orders"),
                rs.getTimestamp("updated_at").toInstant()));
    }

    @Transactional(readOnly = true)
    public boolean customerOrdersAllowed() {
        Boolean enabled = jdbc.queryForObject(
            "SELECT allow_customer_orders FROM cafe_profile WHERE id = 1", Boolean.class);
        return Boolean.TRUE.equals(enabled);
    }

    @Transactional
    public CafeProfile update(String displayName, String tagline, String email, String phone,
                              String address, boolean allowCustomerOrders) {
        jdbc.update("""
            INSERT INTO cafe_profile (id, display_name, tagline, contact_email, contact_phone,
                address, allow_customer_orders, updated_at)
            VALUES (1, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
            ON CONFLICT (id) DO UPDATE SET
                display_name = EXCLUDED.display_name,
                tagline = EXCLUDED.tagline,
                contact_email = EXCLUDED.contact_email,
                contact_phone = EXCLUDED.contact_phone,
                address = EXCLUDED.address,
                allow_customer_orders = EXCLUDED.allow_customer_orders,
                updated_at = CURRENT_TIMESTAMP
            """, displayName.trim(), tagline.trim(), blankToNull(email),
            blankToNull(phone), blankToNull(address), allowCustomerOrders);
        return profile();
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    public record CafeProfile(String displayName, String tagline, String contactEmail,
                              String contactPhone, String address, boolean allowCustomerOrders,
                              Instant updatedAt) {}
}
