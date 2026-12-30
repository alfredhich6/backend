package com.aicafe.inventory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryCostCoverageService {
    private static final int MAX_DAYS = 366;
    private static final int MAX_RECEIPTS = 10000;
    private static final int SCALE = 12;
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE);

    private final InventoryStockMovementRepository movements;

    public InventoryCostCoverageService(InventoryStockMovementRepository movements) {
        this.movements = movements;
    }

    @Transactional(readOnly = true)
    public CostCoverageReport report(LocalDate fromDate, LocalDate toDate, String timeZoneValue) {
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid inclusive date range is required");
        if (ChronoUnit.DAYS.between(fromDate, toDate) + 1 > MAX_DAYS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The reporting range cannot exceed 366 days");

        ZoneId zone = zone(timeZoneValue);
        Instant start = fromDate.atStartOfDay(zone).toInstant();
        Instant end = toDate.plusDays(1).atStartOfDay(zone).toInstant();
        Page<InventoryStockMovement> page = movements
            .findAllByRecordedAtGreaterThanEqualAndRecordedAtLessThanAndMovementTypeIn(
                start, end, List.of("RECEIPT"),
                PageRequest.of(0, MAX_RECEIPTS + 1, Sort.by(Sort.Direction.ASC, "recordedAt")));
        if (page.getTotalElements() > MAX_RECEIPTS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This range contains more than 10,000 receipts. Narrow the date range.");

        Map<String, IngredientAccumulator> grouped = new LinkedHashMap<>();
        int pricedReceipts = 0;
        int unpricedReceipts = 0;
        BigDecimal pricedQuantity = ZERO;
        BigDecimal unpricedQuantity = ZERO;
        BigDecimal totalQuantity = ZERO;

        for (InventoryStockMovement movement : page.getContent()) {
            Ingredient ingredient = movement.getIngredient();
            InventoryLocation location = movement.getLocation();
            String key = ingredient.getId() + "|" + location.getId();
            IngredientAccumulator row = grouped.computeIfAbsent(key,
                ignored -> new IngredientAccumulator(ingredient, location));
            BigDecimal quantity = movement.getQuantityBase();
            totalQuantity = totalQuantity.add(quantity);
            row.totalReceiptCount++;
            row.totalQuantity = row.totalQuantity.add(quantity);

            IngredientPurchasePrice price = movement.getPurchasePrice();
            IngredientPurchasePack pack = movement.getPurchasePack();
            if (price == null || pack == null) {
                unpricedReceipts++;
                unpricedQuantity = unpricedQuantity.add(quantity);
                row.unpricedReceiptCount++;
                row.unpricedQuantity = row.unpricedQuantity.add(quantity);
                continue;
            }

            pricedReceipts++;
            pricedQuantity = pricedQuantity.add(quantity);
            row.pricedReceiptCount++;
            row.pricedQuantity = row.pricedQuantity.add(quantity);
            CurrencyAccumulator currency = row.currencies.computeIfAbsent(price.getCurrency(),
                ignored -> new CurrencyAccumulator(price.getCurrency()));
            currency.receiptCount++;
            currency.quantity = currency.quantity.add(quantity);
            BigDecimal perBaseUnit = price.getPricePerPack()
                .divide(pack.getBaseQuantity(), SCALE, RoundingMode.HALF_UP);
            currency.weightedUnitPriceTotal = currency.weightedUnitPriceTotal
                .add(perBaseUnit.multiply(quantity));
            if (currency.latestEffectiveDate == null || price.getEffectiveDate().isAfter(currency.latestEffectiveDate))
                currency.latestEffectiveDate = price.getEffectiveDate();
        }

        List<IngredientCoverage> ingredients = grouped.values().stream()
            .map(IngredientAccumulator::toRecord)
            .sorted(Comparator.comparing(IngredientCoverage::ingredientName)
                .thenComparing(IngredientCoverage::locationName)).toList();
        BigDecimal coverage = totalQuantity.signum() == 0 ? ZERO
            : pricedQuantity.multiply(BigDecimal.valueOf(100))
                .divide(totalQuantity, 2, RoundingMode.HALF_UP);

        return new CostCoverageReport(fromDate, toDate, zone.getId(), page.getContent().size(),
            pricedReceipts, unpricedReceipts, totalQuantity, pricedQuantity, unpricedQuantity, coverage, ingredients);
    }

    private ZoneId zone(String value) {
        try {
            if (value == null || !ZoneId.getAvailableZoneIds().contains(value))
                throw new DateTimeException("Unknown time zone");
            return ZoneId.of(value);
        } catch (DateTimeException | NullPointerException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid IANA time zone is required");
        }
    }

    private static final class IngredientAccumulator {
        private final Ingredient ingredient;
        private final InventoryLocation location;
        private int totalReceiptCount;
        private int pricedReceiptCount;
        private int unpricedReceiptCount;
        private BigDecimal totalQuantity = ZERO;
        private BigDecimal pricedQuantity = ZERO;
        private BigDecimal unpricedQuantity = ZERO;
        private final Map<String, CurrencyAccumulator> currencies = new LinkedHashMap<>();

        private IngredientAccumulator(Ingredient ingredient, InventoryLocation location) {
            this.ingredient = ingredient;
            this.location = location;
        }

        private IngredientCoverage toRecord() {
            List<CurrencyCoverage> currencyRows = currencies.values().stream()
                .map(CurrencyAccumulator::toRecord)
                .sorted(Comparator.comparing(CurrencyCoverage::currency)).toList();
            BigDecimal coverage = totalQuantity.signum() == 0 ? ZERO
                : pricedQuantity.multiply(BigDecimal.valueOf(100))
                    .divide(totalQuantity, 2, RoundingMode.HALF_UP);
            return new IngredientCoverage(ingredient.getId(), ingredient.getName(), ingredient.getBaseUnit(),
                location.getId(), location.getName(), totalReceiptCount, pricedReceiptCount, unpricedReceiptCount,
                totalQuantity, pricedQuantity, unpricedQuantity, coverage, currencyRows);
        }
    }

    private static final class CurrencyAccumulator {
        private final String currency;
        private int receiptCount;
        private BigDecimal quantity = ZERO;
        private BigDecimal weightedUnitPriceTotal = ZERO;
        private LocalDate latestEffectiveDate;

        private CurrencyAccumulator(String currency) { this.currency = currency; }

        private CurrencyCoverage toRecord() {
            BigDecimal unitPrice = quantity.signum() == 0 ? ZERO
                : weightedUnitPriceTotal.divide(quantity, SCALE, RoundingMode.HALF_UP);
            return new CurrencyCoverage(currency, receiptCount, quantity, unitPrice, latestEffectiveDate);
        }
    }

    public record CurrencyCoverage(String currency, int receiptCount, BigDecimal pricedQuantityBase,
        BigDecimal observedWeightedPurchasePricePerBaseUnit, LocalDate latestPriceEffectiveDate) {}

    public record IngredientCoverage(UUID ingredientId, String ingredientName, String baseUnit,
        UUID locationId, String locationName, int totalReceiptCount, int pricedReceiptCount,
        int unpricedReceiptCount, BigDecimal totalQuantityBase, BigDecimal pricedQuantityBase,
        BigDecimal unpricedQuantityBase, BigDecimal priceCoveragePercent, List<CurrencyCoverage> currencies) {}

    public record CostCoverageReport(LocalDate fromDate, LocalDate toDate, String timeZone,
        int receiptCount, int pricedReceiptCount, int unpricedReceiptCount, BigDecimal totalQuantityBase,
        BigDecimal pricedQuantityBase, BigDecimal unpricedQuantityBase, BigDecimal priceCoveragePercent,
        List<IngredientCoverage> ingredients) {}
}
