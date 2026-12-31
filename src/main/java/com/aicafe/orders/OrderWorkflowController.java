package com.aicafe.orders;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.aicafe.tables.CafeTable;
import com.aicafe.tables.CafeTableRepository;
import com.aicafe.tables.CafeTableStatus;
import com.aicafe.inventory.InventorySaleConsumptionService;
import com.aicafe.staff.StaffRole;
import com.aicafe.staff.StaffUserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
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
    private final InventorySaleConsumptionService saleConsumption;
    private final StaffUserRepository staffUsers;
    private final OrderRefundRepository refunds;

    public OrderWorkflowController(CafeOrderRepository orders, CafeTableRepository tables,
            InventorySaleConsumptionService saleConsumption, StaffUserRepository staffUsers,
            OrderRefundRepository refunds) {
        this.orders = orders;
        this.tables = tables;
        this.saleConsumption = saleConsumption;
        this.staffUsers = staffUsers;
        this.refunds = refunds;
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
                                      @Valid @RequestBody UpdateStatusRequest request,
                                      Authentication authentication) {
        CafeOrder order = orders.findByPublicIdForUpdate(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        UUID assignedTableId = order.getTableId();
        try {
            if (request.status() == OrderStatus.COMPLETED) {
                if (request.payment() == null) {
                    throw new IllegalArgumentException("Confirm whether payment was received before completing the order");
                }
                order.complete(request.payment().method(), request.payment().amount(), request.payment().paid());
                saleConsumption.consumeForCompletedOrder(order, authentication == null ? "system" : authentication.getName());
            } else {
                if (request.payment() != null) {
                    throw new IllegalArgumentException("Payment confirmation is only accepted when completing an order");
                }
                order.transitionTo(request.status());
            }
        } catch (IllegalStateException | IllegalArgumentException exception) {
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

    @PostMapping("/{publicId}/discount")
    @Transactional
    public OrderResponse applyDiscount(@PathVariable UUID publicId,
            @Valid @RequestBody DiscountRequest request, Authentication authentication) {
        requireManager(authentication);
        CafeOrder order = orders.findByPublicIdForUpdate(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (order.getDiscountType() != null) {
            boolean sameRequest = order.getDiscountType().equals(request.type().name())
                && order.getDiscountValue() != null && order.getDiscountValue().compareTo(request.value()) == 0
                && order.getDiscountReason() != null && order.getDiscountReason().equals(request.reason().trim());
            if (sameRequest) return response(order);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A different discount has already been applied to this order");
        }
        try {
            order.applyDiscount(request.type(), request.value(), request.reason(), authentication.getName());
        } catch (IllegalStateException | IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, failure.getMessage(), failure);
        }
        return response(order);
    }

    @PostMapping("/{publicId}/refunds")
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public OrderResponse recordRefund(@PathVariable UUID publicId,
            @Valid @RequestBody RefundRequest request, Authentication authentication) {
        requireManager(authentication);
        String fingerprint = refundFingerprint(publicId, request);
        OrderRefund existing = refunds.findByRequestKey(request.requestKey().trim()).orElse(null);
        if (existing != null) {
            if (!existing.getOrder().getPublicId().equals(publicId)
                    || !existing.getPayloadFingerprint().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This refund request key was already used with different refund details");
            return response(existing.getOrder());
        }
        CafeOrder order = orders.findByPublicIdForUpdate(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        existing = refunds.findByRequestKey(request.requestKey().trim()).orElse(null);
        if (existing != null) {
            if (!existing.getOrder().getPublicId().equals(publicId)
                    || !existing.getPayloadFingerprint().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This refund request key was already used with different refund details");
            return response(order);
        }
        BigDecimal alreadyRefunded = refunds.totalRefunded(order.getId());
        BigDecimal remaining = order.getPaidAmount() == null
            ? BigDecimal.ZERO : order.getPaidAmount().subtract(alreadyRefunded);
        if (request.amount().compareTo(remaining) > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Refund exceeds the remaining amount paid for this order");
        OrderRefund refund = new OrderRefund(order, request.amount(), request.method(),
            request.reason(), request.reference(), authentication.getName(), request.requestKey().trim(), fingerprint);
        try {
            order.recordRefund(request.amount(), alreadyRefunded.add(request.amount()));
        } catch (IllegalStateException | IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, failure.getMessage(), failure);
        }
        refunds.saveAndFlush(refund);
        orders.saveAndFlush(order);
        return response(order);
    }

    private String refundFingerprint(UUID publicId, RefundRequest request) {
        StringBuilder canonical = new StringBuilder();
        appendFingerprintField(canonical, publicId.toString());
        appendFingerprintField(canonical, request.amount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
        appendFingerprintField(canonical, request.method().name());
        appendFingerprintField(canonical, request.reason().trim());
        appendFingerprintField(canonical, request.reference());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private void appendFingerprintField(StringBuilder target, String value) {
        String safe = value == null ? "" : value;
        target.append(safe.length()).append(':').append(safe);
    }

    private void requireManager(Authentication authentication) {
        boolean manager = authentication != null && staffUsers.findByUsernameIgnoreCase(authentication.getName())
            .filter(user -> user.isActive() && user.getRole() == StaffRole.MANAGER).isPresent();
        if (!manager) throw new ResponseStatusException(HttpStatus.FORBIDDEN,
            "Only an active Manager can apply discounts or record refunds");
    }

    @PostMapping("/{publicId}/inventory-costing/retry")
    @Transactional
    public OrderResponse retryInventoryCosting(@PathVariable UUID publicId, Authentication authentication) {
        boolean manager = authentication != null && staffUsers.findByUsernameIgnoreCase(authentication.getName())
            .filter(user -> user.isActive() && user.getRole() == StaffRole.MANAGER).isPresent();
        if (!manager) throw new ResponseStatusException(HttpStatus.FORBIDDEN,
            "Only an active Manager can retry completed-order inventory costing");

        CafeOrder order = orders.findByPublicIdForUpdate(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (!"COMPLETED".equals(order.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only completed orders can have inventory costing retried");
        if ("POSTED".equals(order.getInventoryCostingStatus())) return response(order);
        if (!"PENDING".equals(order.getInventoryCostingStatus()) || !order.isInventoryCostingRetryable())
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "This order's inventory costing is not eligible for retry; its saved recipe snapshot needs correction for future orders");
        saleConsumption.consumeForCompletedOrder(order, authentication.getName());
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
        List<RefundView> refundViews = refunds.findByOrder_IdOrderByRecordedAtDesc(order.getId()).stream()
            .map(refund -> new RefundView(refund.getId(), refund.getAmount(), refund.getMethod().name(),
                refund.getReason(), refund.getReference(), refund.getRecordedAt(), refund.getRecordedBy()))
            .toList();
        return new OrderResponse(order.getPublicId(), order.getStatus(), order.getOrderType(),
            order.getCustomerName(), order.getTotal(), order.getCreatedAt(), order.getUpdatedAt(), order.getCompletedAt(),
            order.getTableId(), order.getPaymentStatus(), order.getPaymentMethod(),
            order.getPaidAmount(), order.getPaidAt(), order.getSubtotal(), order.getDiscountAmount(),
            order.getDiscountType(), order.getDiscountValue(), order.getDiscountReason(),
            order.getDiscountAppliedAt(), order.getDiscountAppliedBy(), order.getRefundedAmount(),
            order.getRemainingRefundableAmount(), refundViews, order.getInventoryCostingStatus(),
            isManager() ? order.getInventoryCogsAmount() : null,
            isManager() ? order.getInventoryCogsCurrency() : null, order.getInventoryCostingNote(), order.isInventoryCostingRetryable(), items);
    }

    private boolean isManager() {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        return current != null && current.getAuthorities().stream()
            .anyMatch(authority -> "ROLE_MANAGER".equals(authority.getAuthority()));
    }

    public record UpdateStatusRequest(@NotNull OrderStatus status, @Valid PaymentConfirmation payment) {}
    public record DiscountRequest(@NotNull DiscountType type,
        @NotNull @DecimalMin("0.01") @Digits(integer = 3, fraction = 2) BigDecimal value,
        @NotBlank @Size(max = 500) String reason) {}
    public record RefundRequest(@NotBlank @Size(max = 64) String requestKey,
        @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount,
        @NotNull PaymentMethod method, @NotBlank @Size(max = 500) String reason,
        @Size(max = 120) String reference) {}
    public record RefundView(UUID id, BigDecimal amount, String method, String reason,
        String reference, Instant recordedAt, String recordedBy) {}
    public record PaymentConfirmation(@NotNull Boolean paid, PaymentMethod method,
                                      @jakarta.validation.constraints.DecimalMin("0.01")
                                      @jakarta.validation.constraints.Digits(integer = 8, fraction = 2)
                                      BigDecimal amount) {}
    public record AssignTableRequest(UUID tableId) {}
    public record OrderItemResponse(UUID menuItemId, String name, int quantity, BigDecimal unitPrice) {}
    public record OrderResponse(UUID id, String status, String orderType, String customerName,
                                BigDecimal total, Instant createdAt, Instant updatedAt, Instant completedAt, UUID tableId,
                                String paymentStatus, String paymentMethod, BigDecimal paidAmount,
                                Instant paidAt, BigDecimal subtotal, BigDecimal discountAmount,
                                String discountType, BigDecimal discountValue, String discountReason,
                                Instant discountAppliedAt, String discountAppliedBy, BigDecimal refundedAmount,
                                BigDecimal remainingRefundableAmount, List<RefundView> refunds,
                                String inventoryCostingStatus, BigDecimal inventoryCogsAmount,
                                String inventoryCogsCurrency, String inventoryCostingNote,
                                boolean inventoryCostingRetryable, List<OrderItemResponse> items) {}
}
