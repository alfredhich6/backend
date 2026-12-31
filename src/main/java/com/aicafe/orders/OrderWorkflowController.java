package com.aicafe.orders;

import com.aicafe.finance.AccountingSalesPostingService;
import com.aicafe.finance.AccountingInventoryPostingService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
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
    private final OrderAdjustmentRepository adjustments;
    private final OrderRefundRepository refunds;
    private final AccountingSalesPostingService accountingSalesPosting;
    private final AccountingInventoryPostingService accountingInventoryPosting;

    public OrderWorkflowController(CafeOrderRepository orders, CafeTableRepository tables,
            InventorySaleConsumptionService saleConsumption, StaffUserRepository staffUsers,
            OrderAdjustmentRepository adjustments, OrderRefundRepository refunds,AccountingSalesPostingService accountingSalesPosting,AccountingInventoryPostingService accountingInventoryPosting) {
        this.orders = orders;
        this.tables = tables;
        this.saleConsumption = saleConsumption;
        this.staffUsers = staffUsers;
        this.adjustments = adjustments;
        this.refunds = refunds;
        this.accountingSalesPosting=accountingSalesPosting;
        this.accountingInventoryPosting=accountingInventoryPosting;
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
                order.complete(request.payment().method(), request.payment().amount(), request.payment().paid(), request.payment().tipAmount());
                saleConsumption.consumeForCompletedOrder(order, authentication == null ? "system" : authentication.getName());
                accountingSalesPosting.postOrderCompletion(order, authentication == null ? "system" : authentication.getName());
                accountingInventoryPosting.postOrderCogs(order, authentication == null ? "system" : authentication.getName());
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


    @PostMapping("/{publicId}/discounts")
    @Transactional
    public OrderResponse applyDiscount(@PathVariable UUID publicId,
            @Valid @RequestBody DiscountRequest request, Authentication authentication) {
        requireManager(authentication);
        CafeOrder order = orders.findByPublicIdForUpdate(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        String reason = request.reason().trim();
        if (reason.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A discount reason is required");
        String fingerprint = fingerprint("DISCOUNT", publicId.toString(), request.method(),
            request.value().stripTrailingZeros().toPlainString(), request.itemId() == null ? "" : request.itemId().toString(), reason);
        var priorAdjustment = adjustments.findByRequestId(request.requestId()).orElse(null);
        if (priorAdjustment != null) {
            if (!priorAdjustment.getOrderPublicId().equals(publicId) || !priorAdjustment.getRequestFingerprint().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This request ID was already used with different discount details");
            return response(order);
        }
        if (!"RECEIVED".equals(order.getStatus()) && !"ACCEPTED".equals(order.getStatus())
                && !"PREPARING".equals(order.getStatus()) && !"READY".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Discounts can only be applied before order completion");
        }
        BigDecimal eligible;
        CafeOrderItem item = null;
        if (request.itemId() != null) {
            item = order.getItems().stream().filter(line -> line.getId().equals(request.itemId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order item not found"));
            eligible = item.getGrossAmount().subtract(item.getDiscountTotal());
        } else {
            eligible = order.getSubtotal().subtract(order.getDiscountTotal());
        }
        BigDecimal beforeAmount = eligible.setScale(2, java.math.RoundingMode.HALF_UP);
        BigDecimal applied;
        if ("PERCENTAGE".equals(request.method())) {
            if (request.value().compareTo(new BigDecimal("100")) > 0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Percentage discount cannot exceed 100%");
            applied = eligible.multiply(request.value()).divide(new BigDecimal("100"), 2, java.math.RoundingMode.HALF_UP);
        } else {
            applied = request.value().setScale(2, java.math.RoundingMode.HALF_UP);
        }
        if (applied.signum() <= 0 || applied.compareTo(eligible) > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Discount must be positive and cannot exceed the remaining eligible amount");
        try {
            if (item != null) item.applyDiscount(applied);
            order.applyDiscount(applied);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        }
        adjustments.save(new OrderAdjustment(order, item, request.requestId(), fingerprint, request.method(), request.value(), applied,
            beforeAmount, beforeAmount.subtract(applied).setScale(2, java.math.RoundingMode.HALF_UP), reason, authentication.getName()));
        return response(order);
    }

    @PostMapping("/{publicId}/discounts/{adjustmentId}/reversal")
    @Transactional
    public OrderResponse reverseDiscount(@PathVariable UUID publicId, @PathVariable UUID adjustmentId,
            @Valid @RequestBody DiscountReversalRequest request, Authentication authentication) {
        requireManager(authentication);
        CafeOrder order = orders.findByPublicIdForUpdate(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        String reason = request.reason().trim();
        if (reason.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A reversal reason is required");
        String fingerprint = fingerprint("DISCOUNT_REVERSAL", publicId.toString(), adjustmentId.toString(), reason);
        var priorRequest = adjustments.findByRequestId(request.requestId()).orElse(null);
        if (priorRequest != null) {
            if (!priorRequest.getOrderPublicId().equals(publicId) || !priorRequest.getRequestFingerprint().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This request ID was already used with different reversal details");
            return response(order);
        }
        if (!List.of("RECEIVED", "ACCEPTED", "PREPARING", "READY").contains(order.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Discounts can only be reversed before order completion");
        OrderAdjustment original = adjustments.findById(adjustmentId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Discount record not found"));
        if (!original.getOrderPublicId().equals(publicId) || !"DISCOUNT".equals(original.getAdjustmentType()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only an original discount on this order can be reversed");
        if (adjustments.existsByReversalOfId(adjustmentId))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This discount has already been reversed");
        CafeOrderItem item = original.getOrderItemId() == null ? null : order.getItems().stream()
            .filter(line -> line.getId().equals(original.getOrderItemId())).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "The discounted order item is no longer available"));
        BigDecimal amount = original.getAppliedAmount();
        BigDecimal before = item == null ? order.getSubtotal().subtract(order.getDiscountTotal()).setScale(2, java.math.RoundingMode.HALF_UP)
            : item.getGrossAmount().subtract(item.getDiscountTotal()).setScale(2, java.math.RoundingMode.HALF_UP);
        try {
            if (item != null) item.reverseDiscount(amount);
            order.reverseDiscount(amount);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        }
        BigDecimal after = before.add(amount).setScale(2, java.math.RoundingMode.HALF_UP);
        adjustments.save(new OrderAdjustment(order, item, request.requestId(), fingerprint,
            "DISCOUNT_REVERSAL", adjustmentId, "REVERSAL", amount, amount, before, after, reason, authentication.getName()));
        return response(order);
    }

    @PostMapping("/{publicId}/refunds")
    @Transactional
    public OrderResponse recordRefund(@PathVariable UUID publicId,
            @Valid @RequestBody RefundRequest request, Authentication authentication) {
        requireManager(authentication);
        CafeOrder order = orders.findByPublicIdForUpdate(publicId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (!"COMPLETED".equals(order.getStatus()) || !"PAID".equals(order.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only completed, paid orders can be refunded");
        }
        String reason = request.reason().trim();
        if (reason.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A refund reason is required");
        String fingerprint = fingerprint("REFUND", publicId.toString(),
            request.amount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(), request.method(), reason);
        var priorRefund = refunds.findByRequestId(request.requestId()).orElse(null);
        if (priorRefund != null) {
            if (!priorRefund.getOrderPublicId().equals(publicId) || !priorRefund.getRequestFingerprint().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This request ID was already used with different refund details");
            return response(order);
        }
        List<OrderRefund> priorRefunds = refunds.findAllByOrder_IdOrderByRecordedAtAsc(order.getId());
        BigDecimal alreadyRefunded = priorRefunds.stream().map(OrderRefund::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal priorTaxRefunded = priorRefunds.stream().map(OrderRefund::getTaxAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal priorTipRefunded = priorRefunds.stream().map(OrderRefund::getTipAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal remaining = order.getPaidAmount().subtract(alreadyRefunded);
        BigDecimal amount = request.amount().setScale(2, java.math.RoundingMode.HALF_UP);
        if (amount.signum() <= 0 || amount.compareTo(remaining) > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Refund cannot exceed the amount actually collected and not previously refunded");
        BigDecimal cumulativeRefund = alreadyRefunded.add(amount);
        BigDecimal targetTaxRefund = proportionalRefund(order.getTaxAmount(), cumulativeRefund, order.getPaidAmount());
        BigDecimal targetTipRefund = proportionalRefund(order.getTipAmount(), cumulativeRefund, order.getPaidAmount());
        BigDecimal taxRefund = targetTaxRefund.subtract(priorTaxRefunded).setScale(2, java.math.RoundingMode.HALF_UP);
        BigDecimal tipRefund = targetTipRefund.subtract(priorTipRefunded).setScale(2, java.math.RoundingMode.HALF_UP);
        OrderRefund savedRefund=refunds.saveAndFlush(new OrderRefund(order, request.requestId(), fingerprint, amount, taxRefund, tipRefund,
            request.method(), reason, authentication.getName()));
        accountingSalesPosting.postRefund(order,savedRefund,authentication.getName());
        return response(order);
    }

    private BigDecimal proportionalRefund(BigDecimal component, BigDecimal cumulativeRefund, BigDecimal collected) {
        if (component == null || component.signum() == 0 || cumulativeRefund.signum() == 0) return BigDecimal.ZERO.setScale(2);
        if (cumulativeRefund.compareTo(collected) >= 0) return component.setScale(2, java.math.RoundingMode.HALF_UP);
        return component.multiply(cumulativeRefund)
            .divide(collected, 2, java.math.RoundingMode.HALF_UP);
    }

    private String fingerprint(String... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : parts) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                digest.update((byte) (bytes.length >>> 24));
                digest.update((byte) (bytes.length >>> 16));
                digest.update((byte) (bytes.length >>> 8));
                digest.update((byte) bytes.length);
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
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
        accountingInventoryPosting.postOrderCogs(order,authentication.getName());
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
            .map(item -> new OrderItemResponse(item.getId(), item.getMenuItemId(), item.getItemName(),
                item.getQuantity(), item.getUnitPrice(), item.getDiscountTotal()))
            .toList();
        BigDecimal refunded = refunds.totalRefunded(order.getId());
        return new OrderResponse(order.getPublicId(), order.getStatus(), order.getOrderType(),
            order.getCustomerName(), order.getSubtotal(), order.getDiscountTotal(), order.getTotal(), order.getSalesCurrency(),
            order.isTaxConfigured(), order.getTaxName(), order.getTaxRate(), order.getTaxPricingMode(), order.getTaxAmount(), order.getTipAmount(),
            refunded == null ? BigDecimal.ZERO : refunded,
            adjustments.findAllByOrder_IdOrderByRecordedAtAsc(order.getId()).stream()
                .map(a -> new AdjustmentResponse(a.getId(), a.getOrderItemId(), a.getAdjustmentType(), a.getReversalOfId(), a.getMethod(), a.getInputValue(), a.getAppliedAmount(), a.getAmountBefore(), a.getAmountAfter(), a.getReason(), a.getRecordedBy(), a.getRecordedAt())).toList(),
            refunds.findAllByOrder_IdOrderByRecordedAtAsc(order.getId()).stream()
                .map(r -> new RefundResponse(r.getId(), r.getAmount(), r.getTaxAmount(), r.getTipAmount(), r.getMethod(), r.getReason(), r.getRecordedBy(), r.getRecordedAt())).toList(),
            order.getCreatedAt(), order.getUpdatedAt(),
            order.getTableId(), order.getPaymentStatus(), order.getPaymentMethod(),
            order.getPaidAmount(), order.getPaidAt(), order.getInventoryCostingStatus(),
            isManager() ? order.getInventoryCogsAmount() : null,
            isManager() ? order.getInventoryCogsCurrency() : null, order.getInventoryCostingNote(), order.isInventoryCostingRetryable(), items);
    }

    private boolean isManager() {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        return current != null && current.getAuthorities().stream()
            .anyMatch(authority -> "ROLE_MANAGER".equals(authority.getAuthority()));
    }

    public record UpdateStatusRequest(@NotNull OrderStatus status, @Valid PaymentConfirmation payment) {}
    public record PaymentConfirmation(@NotNull Boolean paid, PaymentMethod method,
                                      @jakarta.validation.constraints.DecimalMin("0.01")
                                      @jakarta.validation.constraints.Digits(integer = 8, fraction = 2)
                                      BigDecimal amount,
                                      @jakarta.validation.constraints.DecimalMin("0.00")
                                      @jakarta.validation.constraints.Digits(integer = 8, fraction = 2)
                                      BigDecimal tipAmount) {}
    public record AssignTableRequest(UUID tableId) {}
    public record DiscountRequest(@NotNull UUID requestId, @NotNull @jakarta.validation.constraints.Pattern(regexp = "FIXED|PERCENTAGE") String method,
            @NotNull @jakarta.validation.constraints.DecimalMin("0.01") @jakarta.validation.constraints.Digits(integer = 8, fraction = 2) BigDecimal value,
            UUID itemId, @NotNull @jakarta.validation.constraints.Size(min = 1, max = 500) String reason) {}
    public record DiscountReversalRequest(@NotNull UUID requestId, @NotNull @jakarta.validation.constraints.Size(min = 1, max = 500) String reason) {}
    public record RefundRequest(@NotNull UUID requestId, @NotNull @jakarta.validation.constraints.DecimalMin("0.01") @jakarta.validation.constraints.Digits(integer = 8, fraction = 2) BigDecimal amount,
            @NotNull @jakarta.validation.constraints.Pattern(regexp = "CASH|CARD|OTHER") String method,
            @NotNull @jakarta.validation.constraints.Size(min = 1, max = 500) String reason) {}
    public record OrderItemResponse(UUID id, UUID menuItemId, String name, int quantity, BigDecimal unitPrice, BigDecimal discountTotal) {}
    public record AdjustmentResponse(UUID id, UUID itemId, String adjustmentType, UUID reversalOfId, String method, BigDecimal inputValue, BigDecimal appliedAmount, BigDecimal amountBefore, BigDecimal amountAfter, String reason, String recordedBy, Instant recordedAt) {}
    public record RefundResponse(UUID id, BigDecimal amount, BigDecimal taxAmount, BigDecimal tipAmount, String method, String reason, String recordedBy, Instant recordedAt) {}
    public record OrderResponse(UUID id, String status, String orderType, String customerName,
                                BigDecimal subtotal, BigDecimal discountTotal, BigDecimal total, String salesCurrency,
                                boolean taxConfigured, String taxName, BigDecimal taxRate, String taxPricingMode,
                                BigDecimal taxAmount, BigDecimal tipAmount, BigDecimal refundedAmount,
                                List<AdjustmentResponse> discounts, List<RefundResponse> refunds,
                                Instant createdAt, Instant updatedAt, UUID tableId,
                                String paymentStatus, String paymentMethod, BigDecimal paidAmount,
                                Instant paidAt, String inventoryCostingStatus, BigDecimal inventoryCogsAmount,
                                String inventoryCogsCurrency, String inventoryCostingNote, boolean inventoryCostingRetryable, List<OrderItemResponse> items) {}
}
