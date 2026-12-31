package com.aicafe.finance;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "daily_sales_closeouts",
    uniqueConstraints = @UniqueConstraint(name = "uq_daily_closeout_business_day",
        columnNames = {"business_date", "time_zone"}))
public class DailySalesCloseout {
    @Id @GeneratedValue private UUID id;
    @Column(name = "business_date", nullable = false) private LocalDate businessDate;
    @Column(name = "time_zone", nullable = false, length = 64) private String timeZone;
    @Column(name = "opening_cash", nullable = false, precision = 12, scale = 2) private BigDecimal openingCash;
    @Column(nullable = false, length = 16) private String status;
    @Column(name = "opened_at", nullable = false) private Instant openedAt;
    @Column(name = "opened_by", nullable = false, length = 32) private String openedBy;
    @Column(name = "closed_at") private Instant closedAt;
    @Column(name = "closed_by", length = 32) private String closedBy;

    @Column(name = "completed_order_count") private Integer completedOrderCount;
    @Column(name = "paid_order_count") private Integer paidOrderCount;
    @Column(name = "unpaid_order_count") private Integer unpaidOrderCount;
    @Column(name = "comped_order_count", nullable = false) private Integer compedOrderCount = 0;
    @Column(name = "discount_total", nullable = false, precision = 12, scale = 2) private BigDecimal discountTotal = BigDecimal.ZERO;
    @Column(name = "refund_total", nullable = false, precision = 12, scale = 2) private BigDecimal refundTotal = BigDecimal.ZERO;
    @Column(name = "gross_sales", precision = 12, scale = 2) private BigDecimal grossSales;
    @Column(name = "cash_collected", precision = 12, scale = 2) private BigDecimal cashCollected;
    @Column(name = "card_collected", precision = 12, scale = 2) private BigDecimal cardCollected;
    @Column(name = "other_collected", precision = 12, scale = 2) private BigDecimal otherCollected;
    @Column(name = "unpaid_balance", precision = 12, scale = 2) private BigDecimal unpaidBalance;
    @Column(name = "counted_cash", precision = 12, scale = 2) private BigDecimal countedCash;
    @Column(name = "expected_cash", precision = 12, scale = 2) private BigDecimal expectedCash;
    @Column(name = "cash_variance", precision = 12, scale = 2) private BigDecimal cashVariance;
    @Column(name = "external_card_batch_total", precision = 12, scale = 2) private BigDecimal externalCardBatchTotal;
    @Column(name = "card_variance", precision = 12, scale = 2) private BigDecimal cardVariance;
    @Column(name = "variance_reason", length = 500) private String varianceReason;
    @Column(length = 1000) private String notes;
    @Version private Long version;

    protected DailySalesCloseout() {}

    public DailySalesCloseout(LocalDate businessDate, String timeZone, BigDecimal openingCash, String openedBy) {
        this.businessDate = businessDate;
        this.timeZone = timeZone;
        this.openingCash = openingCash;
        this.openedBy = openedBy;
        this.openedAt = Instant.now();
        this.status = "OPEN";
    }

    public void close(int completedOrderCount, int paidOrderCount, int unpaidOrderCount, int compedOrderCount,
                      BigDecimal grossSales, BigDecimal discountTotal, BigDecimal refundTotal,
                      BigDecimal cashCollected, BigDecimal cardCollected,
                      BigDecimal otherCollected, BigDecimal unpaidBalance, BigDecimal countedCash,
                      BigDecimal externalCardBatchTotal, String varianceReason, String notes,
                      String closedBy) {
        if (!"OPEN".equals(status)) throw new IllegalStateException("This closeout is already closed");
        this.completedOrderCount = completedOrderCount;
        this.paidOrderCount = paidOrderCount;
        this.unpaidOrderCount = unpaidOrderCount;
        this.compedOrderCount = compedOrderCount;
        this.discountTotal = discountTotal;
        this.refundTotal = refundTotal;
        this.grossSales = grossSales;
        this.cashCollected = cashCollected;
        this.cardCollected = cardCollected;
        this.otherCollected = otherCollected;
        this.unpaidBalance = unpaidBalance;
        this.countedCash = countedCash;
        this.expectedCash = openingCash.add(cashCollected);
        this.cashVariance = countedCash.subtract(expectedCash);
        this.externalCardBatchTotal = externalCardBatchTotal;
        this.cardVariance = externalCardBatchTotal.subtract(cardCollected);
        this.varianceReason = blankToNull(varianceReason);
        this.notes = blankToNull(notes);
        this.closedBy = closedBy;
        this.closedAt = Instant.now();
        this.status = "CLOSED";
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public UUID getId() { return id; }
    public LocalDate getBusinessDate() { return businessDate; }
    public String getTimeZone() { return timeZone; }
    public BigDecimal getOpeningCash() { return openingCash; }
    public String getStatus() { return status; }
    public Instant getOpenedAt() { return openedAt; }
    public String getOpenedBy() { return openedBy; }
    public Instant getClosedAt() { return closedAt; }
    public String getClosedBy() { return closedBy; }
    public Integer getCompletedOrderCount() { return completedOrderCount; }
    public Integer getPaidOrderCount() { return paidOrderCount; }
    public Integer getUnpaidOrderCount() { return unpaidOrderCount; }
    public Integer getCompedOrderCount() { return compedOrderCount; }
    public BigDecimal getDiscountTotal() { return discountTotal; }
    public BigDecimal getRefundTotal() { return refundTotal; }
    public BigDecimal getGrossSales() { return grossSales; }
    public BigDecimal getCashCollected() { return cashCollected; }
    public BigDecimal getCardCollected() { return cardCollected; }
    public BigDecimal getOtherCollected() { return otherCollected; }
    public BigDecimal getUnpaidBalance() { return unpaidBalance; }
    public BigDecimal getCountedCash() { return countedCash; }
    public BigDecimal getExpectedCash() { return expectedCash; }
    public BigDecimal getCashVariance() { return cashVariance; }
    public BigDecimal getExternalCardBatchTotal() { return externalCardBatchTotal; }
    public BigDecimal getCardVariance() { return cardVariance; }
    public String getVarianceReason() { return varianceReason; }
    public String getNotes() { return notes; }
}
