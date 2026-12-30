package com.aicafe.inventory;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderItem;
import com.aicafe.orders.CafeOrderRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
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
public class InventoryUsageAnalysisService {
    private static final int MAX_DAYS = 366;
    private static final int MAX_ORDERS = 5000;
    private static final int MAX_MOVEMENTS = 10000;
    private static final int SCALE = 9;
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE);

    private final CafeOrderRepository orders;
    private final InventoryStockMovementRepository movements;

    public InventoryUsageAnalysisService(CafeOrderRepository orders, InventoryStockMovementRepository movements) {
        this.orders = orders;
        this.movements = movements;
    }

    @Transactional(readOnly = true)
    public UsageAnalysis analyze(LocalDate fromDate, LocalDate toDate, String timeZoneValue) {
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid inclusive date range is required");
        if (ChronoUnit.DAYS.between(fromDate, toDate) + 1 > MAX_DAYS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The reporting range cannot exceed 366 days");

        ZoneId zone = zone(timeZoneValue);
        Instant start = fromDate.atStartOfDay(zone).toInstant();
        Instant end = toDate.plusDays(1).atStartOfDay(zone).toInstant();

        Page<CafeOrder> orderPage = orders.findAllByStatusAndUpdatedAtGreaterThanEqualAndUpdatedAtLessThan(
            "COMPLETED", start, end,
            PageRequest.of(0, MAX_ORDERS + 1, Sort.by(Sort.Direction.ASC, "updatedAt")));
        if (orderPage.getTotalElements() > MAX_ORDERS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This range contains more than 5,000 completed orders. Narrow the date range.");

        Map<UUID, UsageAccumulator> theoretical = new LinkedHashMap<>();
        int menuItemUnits = 0;
        int mappedUnits = 0;
        int unmappedUnits = 0;
        int unmappedLines = 0;

        for (CafeOrder order : orderPage.getContent()) {
            for (CafeOrderItem item : order.getItems()) {
                menuItemUnits += item.getQuantity();
                InventoryRecipe recipe = item.getRecipe();
                if (recipe == null) {
                    unmappedUnits += item.getQuantity();
                    unmappedLines++;
                    continue;
                }
                mappedUnits += item.getQuantity();
                BigDecimal portions = BigDecimal.valueOf(item.getQuantity());
                for (InventoryRecipeLine line : recipe.getLines()) {
                    Ingredient ingredient = line.getIngredient();
                    BigDecimal used = line.getQuantityBase().multiply(portions)
                        .divide(recipe.getYieldQuantity(), SCALE, RoundingMode.HALF_UP);
                    UsageAccumulator row = theoretical.computeIfAbsent(ingredient.getId(),
                        ignored -> new UsageAccumulator(ingredient));
                    row.quantity = row.quantity.add(used);
                    row.sourceCount++;
                }
            }
        }

        Page<InventoryStockMovement> movementPage =
            movements.findAllByRecordedAtGreaterThanEqualAndRecordedAtLessThanAndMovementTypeIn(
                start, end, List.of("WASTE", "COUNT_ADJUSTMENT"),
                PageRequest.of(0, MAX_MOVEMENTS + 1, Sort.by(Sort.Direction.ASC, "recordedAt")));
        if (movementPage.getTotalElements() > MAX_MOVEMENTS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This range contains more than 10,000 waste/count movements. Narrow the date range.");

        Map<String, MovementAccumulator> waste = new LinkedHashMap<>();
        Map<String, MovementAccumulator> counts = new LinkedHashMap<>();
        for (InventoryStockMovement movement : movementPage.getContent()) {
            Ingredient ingredient = movement.getIngredient();
            String locationKey = ingredient.getId() + "|" + movement.getLocation().getId();
            if ("WASTE".equals(movement.getMovementType())) {
                MovementAccumulator row = waste.computeIfAbsent(locationKey,
                    ignored -> new MovementAccumulator(ingredient, movement.getLocation()));
                row.quantity = row.quantity.add(movement.getQuantityBase().abs());
                row.count++;
            } else {
                MovementAccumulator row = counts.computeIfAbsent(locationKey,
                    ignored -> new MovementAccumulator(ingredient, movement.getLocation()));
                row.quantity = row.quantity.add(movement.getQuantityBase());
                row.count++;
            }
        }

        return new UsageAnalysis(fromDate, toDate, zone.getId(), orderPage.getContent().size(),
            menuItemUnits, mappedUnits, unmappedUnits, unmappedLines,
            theoretical.values().stream().map(UsageAccumulator::toRecord)
                .sorted(Comparator.comparing(IngredientQuantity::quantityBase).reversed()).toList(),
            waste.values().stream().map(MovementAccumulator::toLocationRecord)
                .sorted(Comparator.comparing(IngredientLocationQuantity::quantityBase).reversed()).toList(),
            counts.values().stream().map(MovementAccumulator::toLocationRecord)
                .sorted(Comparator.comparing(IngredientLocationQuantity::ingredientName)
                    .thenComparing(IngredientLocationQuantity::locationName)).toList());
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

    private static final class UsageAccumulator {
        private final Ingredient ingredient;
        private BigDecimal quantity = ZERO;
        private int sourceCount;
        private UsageAccumulator(Ingredient ingredient) { this.ingredient = ingredient; }
        private IngredientQuantity toRecord() {
            return new IngredientQuantity(ingredient.getId(), ingredient.getName(), ingredient.getBaseUnit(),
                quantity, sourceCount);
        }
    }

    private static final class MovementAccumulator {
        private final Ingredient ingredient;
        private final InventoryLocation location;
        private BigDecimal quantity = ZERO;
        private int count;
        private MovementAccumulator(Ingredient ingredient, InventoryLocation location) {
            this.ingredient = ingredient;
            this.location = location;
        }
        private IngredientLocationQuantity toLocationRecord() {
            return new IngredientLocationQuantity(ingredient.getId(), ingredient.getName(), ingredient.getBaseUnit(),
                location.getId(), location.getName(), quantity, count);
        }
    }

    public record IngredientQuantity(UUID ingredientId, String ingredientName, String baseUnit,
            BigDecimal quantityBase, int sourceCount) {}
    public record IngredientLocationQuantity(UUID ingredientId, String ingredientName, String baseUnit,
            UUID locationId, String locationName, BigDecimal quantityBase, int sourceCount) {}
    public record UsageAnalysis(LocalDate fromDate, LocalDate toDate, String timeZone,
            int completedOrderCount, int menuItemUnits, int recipeMappedUnits, int unmappedMenuItemUnits,
            int unmappedOrderLineCount, List<IngredientQuantity> theoreticalUsage,
            List<IngredientLocationQuantity> recordedWaste, List<IngredientLocationQuantity> countAdjustments) {}
}
