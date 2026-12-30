package com.aicafe.inventory;

import com.aicafe.finance.Supplier;
import com.aicafe.finance.SupplierRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryPurchasePricingService {
    private static final Map<String, BigDecimal> TO_BASE = Map.of(
        "G", new BigDecimal("1"), "KG", new BigDecimal("1000"),
        "ML", new BigDecimal("1"), "L", new BigDecimal("1000"),
        "EACH", new BigDecimal("1"));
    private final IngredientRepository ingredients;
    private final SupplierRepository suppliers;
    private final IngredientPurchasePackRepository packs;
    private final IngredientPurchasePriceRepository prices;

    public InventoryPurchasePricingService(IngredientRepository ingredients, SupplierRepository suppliers,
            IngredientPurchasePackRepository packs, IngredientPurchasePriceRepository prices) {
        this.ingredients = ingredients; this.suppliers = suppliers; this.packs = packs; this.prices = prices;
    }

    @Transactional(readOnly = true)
    public List<PackView> packs() {
        return packs.findAllByOrderByCreatedAtDesc().stream().map(PackView::from).toList();
    }

    @Transactional
    public PackView createPack(UUID ingredientId, UUID supplierId, String label, BigDecimal quantity, String unit) {
        Ingredient ingredient = ingredients.findById(ingredientId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ingredient not found"));
        if (!ingredient.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Ingredient is inactive");
        Supplier supplier = suppliers.findById(supplierId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier not found"));
        if (!supplier.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Supplier is inactive");
        if (quantity == null || quantity.signum() <= 0 || quantity.scale() > 6)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pack quantity must be positive with at most 6 decimal places");
        String normalizedUnit = unit.trim().toUpperCase(Locale.ROOT);
        String base = ingredient.getBaseUnit();
        boolean sameDimension = (Set.of("G", "KG").contains(base) && Set.of("G", "KG").contains(normalizedUnit))
            || (Set.of("ML", "L").contains(base) && Set.of("ML", "L").contains(normalizedUnit))
            || (base.equals("EACH") && normalizedUnit.equals("EACH"));
        if (!sameDimension) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "Purchase unit must match the ingredient base-unit dimension");
        BigDecimal baseQuantity = quantity.multiply(TO_BASE.get(normalizedUnit)).divide(TO_BASE.get(base), 9, RoundingMode.UNNECESSARY);
        IngredientPurchasePack saved = packs.saveAndFlush(new IngredientPurchasePack(
            ingredient, supplier, label, quantity, normalizedUnit, baseQuantity));
        return PackView.from(saved);
    }

    @Transactional(readOnly = true)
    public List<PriceView> prices(UUID packId) {
        if (!packs.existsById(packId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase pack not found");
        return prices.findAllByPurchasePackIdOrderByEffectiveDateDescRecordedAtDesc(packId).stream().map(PriceView::from).toList();
    }

    @Transactional
    public PriceView recordPrice(UUID packId, String currency, BigDecimal amount, LocalDate effectiveDate,
                                 String invoiceReference, String notes, String actor) {
        IngredientPurchasePack pack = packs.findById(packId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Purchase pack not found"));
        if (!pack.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Purchase pack is inactive");
        if (amount == null || amount.signum() <= 0 || amount.scale() > 4)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Price must be positive with at most 4 decimal places");
        if (effectiveDate == null || effectiveDate.isAfter(LocalDate.now()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Effective date cannot be in the future");
        String normalizedCurrency = currency.trim().toUpperCase(Locale.ROOT);
        if (!normalizedCurrency.matches("[A-Z]{3}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Currency must be a 3-letter ISO code");
        return PriceView.from(prices.saveAndFlush(new IngredientPurchasePrice(
            pack, normalizedCurrency, amount, effectiveDate, invoiceReference, notes, actor)));
    }

    public record PackView(UUID id, UUID ingredientId, String ingredientName, String baseUnit, UUID supplierId,
        String supplierName, String packLabel, BigDecimal packQuantity, String packUnit, BigDecimal baseQuantity,
        boolean active, java.time.Instant createdAt) {
        static PackView from(IngredientPurchasePack p) {
            return new PackView(p.getId(), p.getIngredient().getId(), p.getIngredient().getName(), p.getIngredient().getBaseUnit(),
                p.getSupplier().getId(), p.getSupplier().getName(), p.getPackLabel(), p.getPackQuantity(),
                p.getPackUnit(), p.getBaseQuantity(), p.isActive(), p.getCreatedAt());
        }
    }
    public record PriceView(UUID id, UUID purchasePackId, String ingredientName, String supplierName, String packLabel,
        String currency, BigDecimal pricePerPack, LocalDate effectiveDate, String invoiceReference,
        String notes, String recordedBy, java.time.Instant recordedAt) {
        static PriceView from(IngredientPurchasePrice p) {
            IngredientPurchasePack pack = p.getPurchasePack();
            return new PriceView(p.getId(), pack.getId(), pack.getIngredient().getName(), pack.getSupplier().getName(),
                pack.getPackLabel(), p.getCurrency(), p.getPricePerPack(), p.getEffectiveDate(),
                p.getInvoiceReference(), p.getNotes(), p.getRecordedBy(), p.getRecordedAt());
        }
    }
}
