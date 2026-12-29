package com.aicafe.finance;

import com.aicafe.orders.CafeOrder;
import com.aicafe.orders.CafeOrderItem;
import com.aicafe.orders.CafeOrderRepository;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SalesMenuAnalyticsService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final int MAX_DAYS = 366;
    private static final int MAX_ORDERS = 5000;

    private final CafeOrderRepository orders;

    public SalesMenuAnalyticsService(CafeOrderRepository orders) {
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public SalesAnalysis analyze(LocalDate fromDate, LocalDate toDate, String timeZoneValue) {
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid inclusive date range is required");
        }
        if (ChronoUnit.DAYS.between(fromDate, toDate) + 1 > MAX_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The reporting range cannot exceed 366 days");
        }
        ZoneId zone = zone(timeZoneValue);
        Instant start = fromDate.atStartOfDay(zone).toInstant();
        Instant end = toDate.plusDays(1).atStartOfDay(zone).toInstant();
        Page<CafeOrder> page = orders.findAllByStatusAndUpdatedAtGreaterThanEqualAndUpdatedAtLessThan(
            "COMPLETED", start, end,
            PageRequest.of(0, MAX_ORDERS + 1, Sort.by(Sort.Direction.ASC, "updatedAt")));
        if (page.getTotalElements() > MAX_ORDERS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This range contains more than 5,000 completed orders. Narrow the date range to keep the report complete.");
        }

        BigDecimal gross = ZERO;
        int units = 0;
        Map<String, CategoryAccumulator> categories = new LinkedHashMap<>();
        Map<String, ItemAccumulator> items = new LinkedHashMap<>();
        Map<String, ChannelAccumulator> channels = new LinkedHashMap<>();

        for (CafeOrder order : page.getContent()) {
            gross = gross.add(amount(order.getTotal()));
            String channelKey = order.getOrderType() == null ? "UNKNOWN" : order.getOrderType();
            ChannelAccumulator channel = channels.computeIfAbsent(channelKey,
                ignored -> new ChannelAccumulator(channelKey));
            channel.orderIds.add(order.getPublicId());
            channel.grossSales = channel.grossSales.add(amount(order.getTotal()));

            for (CafeOrderItem line : order.getItems()) {
                int quantity = line.getQuantity();
                BigDecimal lineGross = amount(line.getUnitPrice()).multiply(BigDecimal.valueOf(quantity));
                units += quantity;

                String categoryKey = line.getCategoryId() == null
                    ? "legacy:" + (line.getCategoryName() == null ? "unattributed" : line.getCategoryName())
                    : line.getCategoryId() + "|" + categoryName;
                String categoryName = line.getCategoryName() == null || line.getCategoryName().isBlank()
                    ? "Unattributed (legacy orders)" : line.getCategoryName();
                CategoryAccumulator category = categories.computeIfAbsent(categoryKey,
                    ignored -> new CategoryAccumulator(line.getCategoryId(), categoryName));
                category.orderIds.add(order.getPublicId());
                category.quantity += quantity;
                category.grossSales = category.grossSales.add(lineGross);

                String itemKey = line.getMenuItemId() + "|" + line.getItemName();
                ItemAccumulator item = items.computeIfAbsent(itemKey,
                    ignored -> new ItemAccumulator(line.getMenuItemId(), line.getItemName()));
                item.orderIds.add(order.getPublicId());
                item.quantity += quantity;
                item.grossSales = item.grossSales.add(lineGross);
            }
        }

        List<CategorySales> categoryRows = categories.values().stream()
            .map(CategoryAccumulator::toRecord)
            .sorted(Comparator.comparing(CategorySales::grossSales).reversed())
            .toList();
        List<ItemSales> itemRows = items.values().stream()
            .map(ItemAccumulator::toRecord)
            .sorted(Comparator.comparing(ItemSales::grossSales).reversed())
            .toList();
        List<ChannelSales> channelRows = channels.values().stream()
            .map(ChannelAccumulator::toRecord)
            .sorted(Comparator.comparing(ChannelSales::grossSales).reversed())
            .toList();

        return new SalesAnalysis(fromDate, toDate, zone.getId(), page.getContent().size(),
            gross, units, categoryRows, itemRows, channelRows);
    }

    private BigDecimal amount(BigDecimal value) { return value == null ? ZERO : value; }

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

    private static final class CategoryAccumulator {
        private final UUID categoryId;
        private final String categoryName;
        private final Set<UUID> orderIds = new HashSet<>();
        private int quantity;
        private BigDecimal grossSales = ZERO;
        private CategoryAccumulator(UUID id, String name) { categoryId = id; categoryName = name; }
        private CategorySales toRecord() {
            return new CategorySales(categoryId, categoryName, orderIds.size(), quantity, grossSales);
        }
    }

    private static final class ItemAccumulator {
        private final UUID menuItemId;
        private final String itemName;
        private final Set<UUID> orderIds = new HashSet<>();
        private int quantity;
        private BigDecimal grossSales = ZERO;
        private ItemAccumulator(UUID id, String name) { menuItemId = id; itemName = name; }
        private ItemSales toRecord() {
            return new ItemSales(menuItemId, itemName, orderIds.size(), quantity, grossSales);
        }
    }

    private static final class ChannelAccumulator {
        private final String orderType;
        private final Set<UUID> orderIds = new HashSet<>();
        private BigDecimal grossSales = ZERO;
        private ChannelAccumulator(String type) { orderType = type; }
        private ChannelSales toRecord() {
            return new ChannelSales(orderType, orderIds.size(), grossSales);
        }
    }

    public record SalesAnalysis(LocalDate fromDate, LocalDate toDate, String timeZone,
        int completedOrderCount, BigDecimal grossSales, int unitsSold,
        List<CategorySales> categories, List<ItemSales> items, List<ChannelSales> channels) {}
    public record CategorySales(UUID categoryId, String categoryName, int orderCount,
        int quantitySold, BigDecimal grossSales) {}
    public record ItemSales(UUID menuItemId, String itemName, int orderCount,
        int quantitySold, BigDecimal grossSales) {}
    public record ChannelSales(String orderType, int orderCount, BigDecimal grossSales) {}
}
