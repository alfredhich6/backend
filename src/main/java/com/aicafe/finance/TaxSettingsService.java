package com.aicafe.finance;

import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaxSettingsService {
    private final JdbcTemplate jdbc;

    public TaxSettingsService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(readOnly = true)
    public TaxSettings current() {
        return jdbc.queryForObject("""
            SELECT configured, tax_name, rate, pricing_mode, updated_by, updated_at
            FROM cafe_tax_settings WHERE id = 1
            """, (rs, row) -> new TaxSettings(rs.getBoolean("configured"),
                rs.getString("tax_name"), rs.getBigDecimal("rate"),
                rs.getString("pricing_mode"), rs.getString("updated_by"),
                rs.getTimestamp("updated_at").toInstant()));
    }

    @Transactional
    public TaxSettings update(boolean configured, String name, BigDecimal rate,
                              String pricingMode, String updatedBy) {
        jdbc.update("""
            UPDATE cafe_tax_settings
            SET configured = ?, tax_name = ?, rate = ?, pricing_mode = ?,
                updated_by = ?, updated_at = CURRENT_TIMESTAMP
            WHERE id = 1
            """, configured, name.trim(), rate.setScale(4, java.math.RoundingMode.HALF_UP),
            pricingMode, updatedBy);
        return current();
    }

    public record TaxSettings(boolean configured, String name, BigDecimal rate,
                              String pricingMode, String updatedBy, Instant updatedAt) {}
}
