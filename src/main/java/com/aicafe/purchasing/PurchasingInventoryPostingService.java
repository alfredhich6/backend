package com.aicafe.purchasing;

import com.aicafe.inventory.InventoryStockMovementService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PurchasingInventoryPostingService {
    private final PurchaseOrderReceiptLineRepository receiptLines;
    private final InventoryStockMovementService stockMovements;

    public PurchasingInventoryPostingService(PurchaseOrderReceiptLineRepository receiptLines,
            InventoryStockMovementService stockMovements) {
        this.receiptLines = receiptLines;
        this.stockMovements = stockMovements;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void postLine(UUID receiptLineId, BigDecimal exchangeRateToBase,
            LocalDate exchangeRateDate, String exchangeRateSource, String actor) {
        PurchaseOrderReceiptLine receiptLine = receiptLines.findById(receiptLineId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery receipt line not found"));
        String status = receiptLine.getInventoryPostingStatus();
        if ("NOT_LINKED".equals(status) || "POSTED_VALUED".equals(status)) return;

        PurchaseOrderLine orderLine = receiptLine.getPurchaseOrderLine();
        var pack = orderLine.getInventoryPurchasePack();
        var location = orderLine.getInventoryLocation();
        if (pack == null || location == null) {
            receiptLine.markFailed("The order line no longer has a complete Inventory purchase-pack and stock-location mapping.");
            receiptLines.saveAndFlush(receiptLine);
            return;
        }
        PurchaseOrder order = orderLine.getPurchaseOrder();
        BigDecimal sourceAmount = receiptLine.getActualUnitPrice() == null ? BigDecimal.ZERO
            : receiptLine.getActualUnitPrice().multiply(receiptLine.getReceivedQuantity())
                .setScale(9, java.math.RoundingMode.HALF_UP);
        UUID operationId = UUID.nameUUIDFromBytes(("AI_CAFE_PO_RECEIPT_LINE:" + receiptLine.getReceipt().getId()
            + ":" + receiptLine.getId()).getBytes(StandardCharsets.UTF_8));
        InventoryStockMovementService.PurchaseOrderReceiptResult result = stockMovements.receiveFromPurchaseOrder(
            operationId, pack.getId(), location.getId(), receiptLine.getReceivedQuantity(), orderLine.getUnit(),
            order.getCurrency(), sourceAmount, exchangeRateToBase, exchangeRateDate, exchangeRateSource,
            receiptLine.getReceipt().getReference(), actor);
        receiptLine.markPosted(operationId, result.quantityBase(), result.baseCurrency(),
            result.baseValue(), result.valued(), result.note());
        receiptLines.saveAndFlush(receiptLine);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID receiptLineId, String message) {
        receiptLines.findById(receiptLineId).ifPresent(line -> {
            line.markFailed(message == null || message.isBlank()
                ? "Inventory posting failed. Review the stock movement history before retrying."
                : "Inventory posting failed: " + message);
            receiptLines.saveAndFlush(line);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void retryLine(UUID orderId, UUID receiptId, UUID receiptLineId, BigDecimal actualUnitPrice, BigDecimal exchangeRateToBase,
            LocalDate exchangeRateDate, String exchangeRateSource, String actor) {
        PurchaseOrderReceiptLine line = receiptLines.findById(receiptLineId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery receipt line not found"));
        if (!line.getReceipt().getId().equals(receiptId)
                || !line.getReceipt().getPurchaseOrder().getId().equals(orderId))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery receipt line not found");
        if (!"POSTED_UNVALUED".equals(line.getInventoryPostingStatus())
                && !"FAILED".equals(line.getInventoryPostingStatus())
                && !"PENDING".equals(line.getInventoryPostingStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending, failed or unvalued receipt lines can be retried");
        if (actualUnitPrice != null) {
            if (line.getActualUnitPrice() != null && line.getActualUnitPrice().compareTo(actualUnitPrice) != 0)
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An actual receipt unit cost is already recorded. Use a separate valuation adjustment to correct a posted cost.");
            line.setActualUnitPrice(actualUnitPrice);
        }
        postLineInCurrentTransaction(line, exchangeRateToBase, exchangeRateDate, exchangeRateSource, actor);
    }

    private void postLineInCurrentTransaction(PurchaseOrderReceiptLine receiptLine, BigDecimal exchangeRateToBase,
            LocalDate exchangeRateDate, String exchangeRateSource, String actor) {
        PurchaseOrderLine orderLine = receiptLine.getPurchaseOrderLine();
        var pack = orderLine.getInventoryPurchasePack();
        var location = orderLine.getInventoryLocation();
        if (pack == null || location == null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This receipt line has no Inventory mapping and cannot be posted");
        PurchaseOrder order = orderLine.getPurchaseOrder();
        BigDecimal sourceAmount = receiptLine.getActualUnitPrice() == null ? BigDecimal.ZERO
            : receiptLine.getActualUnitPrice().multiply(receiptLine.getReceivedQuantity())
                .setScale(9, java.math.RoundingMode.HALF_UP);
        UUID operationId = UUID.nameUUIDFromBytes(("AI_CAFE_PO_RECEIPT_LINE:" + receiptLine.getReceipt().getId()
            + ":" + receiptLine.getId()).getBytes(StandardCharsets.UTF_8));
        InventoryStockMovementService.PurchaseOrderReceiptResult result = stockMovements.receiveFromPurchaseOrder(
            operationId, pack.getId(), location.getId(), receiptLine.getReceivedQuantity(), orderLine.getUnit(),
            order.getCurrency(), sourceAmount, exchangeRateToBase, exchangeRateDate, exchangeRateSource,
            receiptLine.getReceipt().getReference(), actor);
        receiptLine.markPosted(operationId, result.quantityBase(), result.baseCurrency(),
            result.baseValue(), result.valued(), result.note());
        receiptLines.saveAndFlush(receiptLine);
    }
}
