package com.aicafe.orders;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.aicafe.tables.CafeTable;
import com.aicafe.tables.CafeTableRepository;
import com.aicafe.tables.CafeTableStatus;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/staff/orders")
public class OrderWorkflowController {
    private final CafeOrderRepository orders;
    private final CafeTableRepository tables;

    public OrderWorkflowController(CafeOrderRepository orders, CafeTableRepository tables) {
        this.orders = orders;
        this.tables = tables;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<OrderResponse> list(@RequestParam(required = false) OrderStatus status) {
        return orders.findAllByOrderByCreatedAtAsc().stream()
            .filter(order -> status == null || status.name().equals(order.getStatus()))
            .map(this::response)
            .toList();
    }

    @PatchMapping("/{publicId}/status")
    @Transactional
    public OrderResponse updateStatus(@PathVariable UUID publicId,
                                      @Valid @RequestBody UpdateStatusRequest request) {
        CafeOrder order = orders.findByPublicId(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        UUID assignedTableId = order.getTableId();
        try {
            order.transitionTo(request.status());
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        }

        if (assignedTableId != null
                && (request.status() == OrderStatus.CANCELLED || request.status() == OrderStatus.COMPLETED)
                && !orders.existsByTableIdAndStatusIn(assignedTableId,
                    List.of("RECEIVED", "ACCEPTED", "PREPARING", "READY"))) {
            tables.findById(assignedTableId).ifPresent(table -> {
                if (table.getStatus() == CafeTableStatus.OCCUPIED) {
                    table.updateStatus(CafeTableStatus.AVAILABLE);
                }
            });
        }
        return response(order);
    }

    @PatchMapping("/{publicId}/payment")
    @Transactional
    public OrderResponse recordPayment(@PathVariable UUID publicId,
                                       @Valid @RequestBody RecordPaymentRequest request) {
        CafeOrder order = orders.findByPublicId(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        try {
            order.recordPayment(request.method());
        } catch (IllegalStateException | IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        }
        return response(order);
    }

    @PatchMapping("/{publicId}/table")
    @Transactional
    public OrderResponse assignTable(@PathVariable UUID publicId,
                                     @Valid @RequestBody AssignTableRequest request) {
        CafeOrder order = orders.findByPublicId(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (!"DINE_IN".equals(order.getOrderType())
                || "COMPLETED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Only active dine-in orders can be assigned to a table");
        }
        if (request.tableId() == null) {
            order.assignToTable(null);
            return response(order);
        }
        CafeTable table = tables.findById(request.tableId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Table not found"));
        if (table.getStatus() == CafeTableStatus.RESERVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Reserved tables cannot receive walk-in orders");
        }
        order.assignToTable(table.getId());
        if (table.getStatus() == CafeTableStatus.AVAILABLE) {
            table.updateStatus(CafeTableStatus.OCCUPIED);
        }
        return response(order);
    }

    private OrderResponse response(CafeOrder order) {
        List<OrderItemResponse> items = order.getItems().stream()
            .map(item -> new OrderItemResponse(item.getMenuItemId(), item.getItemName(),
                item.getQuantity(), item.getUnitPrice()))
            .toList();
        return new OrderResponse(order.getPublicId(), order.getStatus(), order.getOrderType(),
            order.getCustomerName(), order.getTotal(), order.getCreatedAt(), order.getUpdatedAt(),
            order.getTableId(), order.getPaymentStatus(), order.getPaymentMethod(),
            order.getPaidAmount(), order.getPaidAt(), items);
    }

    public record UpdateStatusRequest(@NotNull OrderStatus status) {}
    public record RecordPaymentRequest(@NotNull PaymentMethod method) {}
    public record AssignTableRequest(UUID tableId) {}
    public record OrderItemResponse(UUID menuItemId, String name, int quantity, BigDecimal unitPrice) {}
    public record OrderResponse(UUID id, String status, String orderType, String customerName,
                                BigDecimal total, Instant createdAt, Instant updatedAt, UUID tableId,
                                String paymentStatus, String paymentMethod, BigDecimal paidAmount,
                                Instant paidAt, List<OrderItemResponse> items) {}
}
