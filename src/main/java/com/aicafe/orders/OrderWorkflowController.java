package com.aicafe.orders;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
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

    public OrderWorkflowController(CafeOrderRepository orders) {
        this.orders = orders;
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
        try {
            order.transitionTo(request.status());
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        }
        return response(order);
    }

    private OrderResponse response(CafeOrder order) {
        List<OrderItemResponse> items = order.getItems().stream()
            .map(item -> new OrderItemResponse(item.getMenuItemId(), item.getItemName(),
                item.getQuantity(), item.getUnitPrice()))
            .toList();
        return new OrderResponse(order.getPublicId(), order.getStatus(), order.getOrderType(),
            order.getCustomerName(), order.getTotal(), order.getCreatedAt(), order.getUpdatedAt(), items);
    }

    public record UpdateStatusRequest(@NotNull OrderStatus status) {}
    public record OrderItemResponse(UUID menuItemId, String name, int quantity, BigDecimal unitPrice) {}
    public record OrderResponse(UUID id, String status, String orderType, String customerName,
                                BigDecimal total, Instant createdAt, Instant updatedAt, List<OrderItemResponse> items) {}
}
