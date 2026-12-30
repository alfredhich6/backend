package com.aicafe.inventory;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "inventory_currency_change_events")
public class InventoryCurrencyChangeEvent {
    @Id @GeneratedValue private UUID id;
    @Column(name = "request_id", nullable = false, unique = true) private UUID requestId;
    @Column(name = "request_fingerprint", nullable = false, length = 64) private String requestFingerprint;
    @Column(name = "from_currency", nullable = false, length = 3) private String fromCurrency;
    @Column(name = "to_currency", nullable = false, length = 3) private String toCurrency;
    @Column(name = "exchange_rate_to_new_base", nullable = false, precision = 24, scale = 12) private BigDecimal exchangeRate;
    @Column(name = "exchange_rate_date", nullable = false) private LocalDate exchangeRateDate;
    @Column(name = "exchange_rate_source", nullable = false, length = 200) private String exchangeRateSource;
    @Column(nullable = false, length = 500) private String reason;
    @Column(name = "recorded_by", nullable = false, length = 100) private String recordedBy;
    @Column(name = "recorded_at", nullable = false) private Instant recordedAt;
    @Column(name = "effective_at", nullable = false) private Instant effectiveAt;
    @Column(name = "revalued_balance_count", nullable = false) private int revaluedBalanceCount;

    protected InventoryCurrencyChangeEvent() {}

    public InventoryCurrencyChangeEvent(UUID requestId, String fingerprint, String fromCurrency, String toCurrency,
            BigDecimal exchangeRate, LocalDate exchangeRateDate, String exchangeRateSource, String reason,
            String actor, Instant effectiveAt, int revaluedBalanceCount) {
        this.requestId = requestId;
        this.requestFingerprint = fingerprint;
        this.fromCurrency = fromCurrency;
        this.toCurrency = toCurrency;
        this.exchangeRate = exchangeRate;
        this.exchangeRateDate = exchangeRateDate;
        this.exchangeRateSource = exchangeRateSource.trim();
        this.reason = reason.trim();
        this.recordedBy = actor;
        this.recordedAt = Instant.now();
        this.effectiveAt = effectiveAt;
        this.revaluedBalanceCount = revaluedBalanceCount;
    }

    public UUID getId() { return id; }
    public UUID getRequestId() { return requestId; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public String getFromCurrency() { return fromCurrency; }
    public String getToCurrency() { return toCurrency; }
    public BigDecimal getExchangeRate() { return exchangeRate; }
    public LocalDate getExchangeRateDate() { return exchangeRateDate; }
    public String getExchangeRateSource() { return exchangeRateSource; }
    public String getReason() { return reason; }
    public String getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
    public Instant getEffectiveAt() { return effectiveAt; }
    public int getRevaluedBalanceCount() { return revaluedBalanceCount; }
}
