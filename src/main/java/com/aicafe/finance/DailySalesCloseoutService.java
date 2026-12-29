package com.aicafe.finance;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderRepository;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DailySalesCloseoutService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private final DailySalesCloseoutRepository closeouts;
    private final CafeOrderRepository orders;

    public DailySalesCloseoutService(DailySalesCloseoutRepository closeouts, CafeOrderRepository orders) {
        this.closeouts = closeouts;
        this.orders = orders;
    }

    @Transactional
    public DailySalesCloseout open(LocalDate businessDate, String timeZone, BigDecimal openingCash, String openedBy) {
        ZoneId zone = zone(timeZone);
        if (closeouts.findByBusinessDateAndTimeZone(businessDate, zone.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "A closeout already exists for this business date and time zone");
        }
        return closeouts.saveAndFlush(new DailySalesCloseout(businessDate, zone.getId(), openingCash, openedBy));
    }

    @Transactional(readOnly = true)
    public DailySummary summary(LocalDate businessDate, String timeZone) {
        ZoneId zone = zone(timeZone);
        DailySalesCloseout closeout = closeouts.findByBusinessDateAndTimeZone(businessDate, zone.getId()).orElse(null);
        if (closeout != null && "CLOSED".equals(closeout.getStatus())) {
            DailySummary snapshot = DailySummary.from(closeout);
            DailySummary live = calculateLive(businessDate, zone, null);
            boolean changed = snapshot.completedOrderCount() != live.completedOrderCount()
                || different(snapshot.grossSales(), live.grossSales())
                || different(snapshot.cashCollected(), live.cashCollected())
                || different(snapshot.cardCollected(), live.cardCollected())
                || different(snapshot.otherCollected(), live.otherCollected())
                || different(snapshot.unpaidBalance(), live.unpaidBalance());
            return snapshot.withActivityAfterCloseout(changed);
        }
        return calculateLive(businessDate, zone, closeout);
    }

    private DailySummary calculateLive(LocalDate businessDate, ZoneId zone, DailySalesCloseout closeout) {
        Instant start = businessDate.atStartOfDay(zone).toInstant();
        Instant end = businessDate.plusDays(1).atStartOfDay(zone).toInstant();
        List<CafeOrder> completed = orders.findAllByStatusAndUpdatedAtGreaterThanEqualAndUpdatedAtLessThan(
            "COMPLETED", start, end);
        BigDecimal gross = ZERO, cash = ZERO, card = ZERO, other = ZERO, unpaid = ZERO;
        int paidCount = 0, unpaidCount = 0;
        for (CafeOrder order : completed) {
            gross = gross.add(order.getTotal());
            if ("PAID".equals(order.getPaymentStatus())) {
                paidCount++;
                BigDecimal amount = order.getPaidAmount() == null ? ZERO : order.getPaidAmount();
                switch (order.getPaymentMethod() == null ? "" : order.getPaymentMethod()) {
                    case "CASH" -> cash = cash.add(amount);
                    case "CARD" -> card = card.add(amount);
                    case "OTHER" -> other = other.add(amount);
                    default -> { }
                }
            } else {
                unpaidCount++;
                unpaid = unpaid.add(order.getTotal());
            }
        }
        BigDecimal opening = closeout == null ? null : closeout.getOpeningCash();
        BigDecimal expectedCash = opening == null ? null : opening.add(cash);
        return new DailySummary(businessDate, zone.getId(), start, end,
            closeout == null ? null : closeout.getId(),
            closeout == null ? "NOT_OPEN" : "OPEN",
            completed.size(), paidCount, unpaidCount, gross, cash, card, other, unpaid,
            opening, expectedCash, null, null, null, null,
            closeout == null ? null : closeout.getOpenedAt(),
            closeout == null ? null : closeout.getOpenedBy(), null, null, null, null, false);
    }

    @Transactional
    public DailySalesCloseout close(UUID id, BigDecimal countedCash, BigDecimal externalCardBatchTotal,
                                    String varianceReason, String notes, String closedBy) {
        DailySalesCloseout closeout = closeouts.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Closeout not found"));
        if (!"OPEN".equals(closeout.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This closeout is already closed and locked");
        }
        DailySummary current = calculateLive(closeout.getBusinessDate(), zone(closeout.getTimeZone()), closeout);
        BigDecimal cashVariance = countedCash.subtract(current.expectedCash());
        BigDecimal cardVariance = externalCardBatchTotal.subtract(current.cardCollected());
        if ((cashVariance.signum() != 0 || cardVariance.signum() != 0)
                && (varianceReason == null || varianceReason.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "A reason is required when the cash or card-terminal total does not reconcile");
        }
        closeout.close(current.completedOrderCount(), current.paidOrderCount(), current.unpaidOrderCount(),
            current.grossSales(), current.cashCollected(), current.cardCollected(), current.otherCollected(),
            current.unpaidBalance(), countedCash, externalCardBatchTotal, varianceReason, notes, closedBy);
        return closeouts.saveAndFlush(closeout);
    }

    @Transactional(readOnly = true)
    public List<DailySalesCloseout> recent() {
        return closeouts.findTop30ByOrderByOpenedAtDesc();
    }

    private boolean different(BigDecimal left, BigDecimal right) {
        if (left == null || right == null) return left != right;
        return left.compareTo(right) != 0;
    }

    private ZoneId zone(String value) {
        try {
            if (value == null || !ZoneId.getAvailableZoneIds().contains(value)) {
                throw new DateTimeException("Unknown time zone");
            }
            return ZoneId.of(value);
        } catch (DateTimeException | NullPointerException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid IANA time zone is required");
        }
    }

    public record DailySummary(LocalDate businessDate, String timeZone, Instant periodStart, Instant periodEnd,
        UUID closeoutId, String closeoutStatus, int completedOrderCount, int paidOrderCount, int unpaidOrderCount,
        BigDecimal grossSales, BigDecimal cashCollected, BigDecimal cardCollected, BigDecimal otherCollected,
        BigDecimal unpaidBalance, BigDecimal openingCash, BigDecimal expectedCash, BigDecimal countedCash,
        BigDecimal cashVariance, BigDecimal externalCardBatchTotal, BigDecimal cardVariance,
        Instant openedAt, String openedBy, Instant closedAt, String closedBy, String varianceReason, String notes,
        boolean activityAfterCloseout) {
        static DailySummary from(DailySalesCloseout c) {
            Instant start = c.getBusinessDate().atStartOfDay(ZoneId.of(c.getTimeZone())).toInstant();
            Instant end = c.getBusinessDate().plusDays(1).atStartOfDay(ZoneId.of(c.getTimeZone())).toInstant();
            return new DailySummary(c.getBusinessDate(), c.getTimeZone(), start, end, c.getId(), c.getStatus(),
                c.getCompletedOrderCount(), c.getPaidOrderCount(), c.getUnpaidOrderCount(), c.getGrossSales(),
                c.getCashCollected(), c.getCardCollected(), c.getOtherCollected(), c.getUnpaidBalance(),
                c.getOpeningCash(), c.getExpectedCash(), c.getCountedCash(), c.getCashVariance(),
                c.getExternalCardBatchTotal(), c.getCardVariance(), c.getOpenedAt(), c.getOpenedBy(),
                c.getClosedAt(), c.getClosedBy(), c.getVarianceReason(), c.getNotes(), false);
        }

        DailySummary withActivityAfterCloseout(boolean changed) {
            return new DailySummary(businessDate, timeZone, periodStart, periodEnd, closeoutId, closeoutStatus,
                completedOrderCount, paidOrderCount, unpaidOrderCount, grossSales, cashCollected, cardCollected,
                otherCollected, unpaidBalance, openingCash, expectedCash, countedCash, cashVariance,
                externalCardBatchTotal, cardVariance, openedAt, openedBy, closedAt, closedBy, varianceReason,
                notes, changed);
        }
    }
}
