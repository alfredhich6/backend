# Inventory costing policy — moving weighted average

**Status:** Approved policy; valuation foundation, priced-receipt valuation, and stock movement valuation are merged. Manager valuation UI is merged; controlled base-currency revaluation remains planned.
**Initial method:** Moving weighted average (per ingredient and stock location).
**Initial valuation base currency:** EUR.

## Scope and accounting boundary

This policy defines the first inventory-valuation implementation. It does not by itself establish statutory accounts, tax treatment, COGS, margin, or profit. The application must continue to label unvalued or incomplete stock honestly.

All arithmetic uses `BigDecimal`; binary floating-point is prohibited for quantities, exchange rates, unit costs, and values. Persisted monetary values use an explicit scale and rounding policy. Calculations retain extra precision internally and round only at documented persistence/display boundaries.

## Costing grain

Maintain a separate quantity/value/average-cost state for each **ingredient × stock location** pair. The ingredient's canonical base unit remains the quantity unit (G, ML, or EACH). All monetary values in a given state are in the café's effective valuation base currency.

For a valued state:

- `quantity` is the quantity on hand represented by the stock ledger.
- `inventoryValue` is the remaining value in the base currency.
- `movingAverageUnitCost = inventoryValue / quantity` at the defined cost precision.
- A zero-quantity state has zero inventory value and no meaningful unit cost.

The state is a projection/cache over an append-only valuation-event ledger. The ledger is the audit source; no event is edited or deleted to correct a mistake. Corrections use compensating events.

## Receipt formula

For a priced receipt with quantity (q_r), source invoice amount (p_s), source currency (c_s), and Manager-entered exchange rate (x) (base-currency units per one source-currency unit):

`receiptCostBase = sourceAmount × x`

For a receipt already priced in the base currency, the exchange rate is exactly 1 and must be recorded as such.

`newValue = oldValue + receiptCostBase`
`newQuantity = oldQuantity + q_r`
`newAverage = newValue / newQuantity`

The receipt must retain the exact purchase-price record, source currency, source amount, exchange rate, base-currency amount, rate date/source note, actor, and timestamp. The original supplier price record is immutable. A matching request retry must not post a second valuation event.

A receipt with no linked supplier price remains quantity-only and explicitly unvalued. The system must not infer a price from a later or nearby price-history row. A foreign-currency price cannot be valued without an explicit exchange rate. A rate must never be fetched or invented automatically.

## Issues, waste, and transfers

- **Waste / stock issue:** remove quantity at the source location's current moving-average unit cost. Reduce value by quantity × current average. If the stock state is incomplete or unvalued, do not fabricate a cost; retain an explicit unvalued quantity/value state and disclose it.
- **Transfer:** source location removes quantity and value at its current average. Destination receives the same base-currency value and quantity. The transfer does not create purchase cost or change café-wide inventory value (apart from documented rounding). The destination's new average is calculated by blending its prior value with the transferred value.
- **Physical count:** a negative count adjustment removes quantity at the current average. A positive adjustment is a quantity gain with no known purchase cost; it must be recorded as an explicitly unvalued gain unless a Manager supplies and audits an evidenced unit cost. Do not silently assign the current average to found stock. The count variance and valuation effect remain separately visible.

## Opening stock and historical records

Existing stock movements predate valuation and many receipts may have no linked price. They must not be assigned guessed costs or silently backfilled.

Before an ingredient/location pair can be reported as fully valued, a Manager must complete an opening valuation for its current on-hand quantity. The opening event records the counted quantity, total opening value in the current base currency, evidence/reference, actor, timestamp, and effective date. If evidence is unavailable, the pair remains partially/unvalued and all valuation/COGS reporting must show that limitation.

Opening valuation is a one-time controlled initialization per pair. Subsequent corrections are compensating revaluation events with reason and audit metadata, never edits to the opening event.

## Currency policy

- EUR is the initial base currency.
- The base currency is a café setting, not a hard-coded permanent restriction.
- A base-currency change must be a dedicated, Manager-authorized, effective-dated revaluation operation. It requires an explicit conversion rate and reason, records old/new currency, rate, effective date, actor, and timestamp, and creates a new valuation snapshot/event for every valued ingredient/location pair.
- The change must not rewrite supplier invoice currencies, historical exchange rates, prior-period valuation snapshots, or already-issued reports.
- Historical reports use the base currency and valuation events effective for the selected historical period. Reports must never combine amounts from different base currencies without a recorded conversion.
- Do not expose a simple editable currency dropdown until the controlled revaluation workflow is implemented.

## Costs excluded from the first valuation increment

The existing supplier price history does not yet fully describe recoverable/non-recoverable tax treatment, discounts, freight, duties, or other landed costs. The first implementation must clearly identify the cost basis as the recorded supplier price and must not claim tax-adjusted or fully landed cost. Before those components are included, add explicit source fields and allocation rules. No tax rate, discount, or landed cost may be inferred.

## Required invariants and tests

1. Quantity and valuation updates commit atomically with the stock movement.
2. Ingredient-level locking serializes concurrent receipt/issue/count/transfer valuation changes across SQLite and PostgreSQL.
3. Every valued event is append-only, actor-attributed, timestamped, and idempotent by operation/request ID.
4. No negative on-hand quantity or negative inventory value.
5. Transfer-out value equals transfer-in value; transfer preserves total café inventory value.
6. Unpriced and foreign-currency receipts without a rate never enter a valued balance.
7. Opening valuation must match the current stock quantity at the locked ingredient/location pair.
8. Currency changes require explicit revaluation; no mixed-currency average is permitted.
9. Count gains without evidence remain unvalued; count losses use the existing average only when that state is fully valued.
10. Manager-only authorization remains enforced server-side.

## Delivery sequence

1. Add costing-policy/base-currency settings and append-only valuation event/state schema, with forward-only SQLite and PostgreSQL migrations.
2. Add Manager opening valuation and valuation-status/balance APIs; identify unvalued stock explicitly.
3. Integrate priced receipts with manual FX capture and moving-average calculation.
4. Integrate waste, transfers, and physical counts with valuation rules above.
5. Add Inventory UI for valuation setup, rates, audit history, and completeness warnings.
6. Add controlled base-currency revaluation: require a Manager-entered conversion rate (new base units per one old base unit), rate date, source and reason; convert every synchronized valued ingredient/location balance in one transaction; record both a global currency-change audit event and per-balance append-only valuation events; block the change if any positive on-hand quantity is unvalued or out of sync. Never rewrite historical supplier prices, receipt events or prior valuation snapshots.
7. Only then derive recipe costs and theoretical COGS; do not claim realized COGS/profit until stock consumption is tied to actual sold quantities and correction workflows.

The valuation foundation, opening valuation, priced-receipt integration, and waste/transfer/count valuation are merged. Manager valuation UI is merged. Count gains without cost evidence remain explicitly unvalued and make the valuation balance visibly out of sync until a later verified count or controlled cost-evidence workflow resolves the quantity. Controlled base-currency revaluation is merged in backend PR #50. No production database migration or deployment is part of this work.


## Controlled base-currency change policy
- The initial base currency is EUR, but it is not permanent. A Manager may change it only through the dedicated audited workflow.
- The Manager must supply the exchange rate as **new base currency units per one old base currency unit**, plus the rate date, a source note and a reason. The application does not fetch or invent rates.
- All non-zero on-hand ingredient/location quantities must have a fully synchronized valuation in the current base currency. If any quantity is unvalued or out of sync, the entire currency change is rejected. Resolve the stock evidence first; do not partially convert the café.
- The conversion updates every existing valued ingredient/location snapshot in one transaction, preserves quantity, converts value using decimal-safe rounding, and records the old currency/value, new currency/value, rate, rate date/source, actor, reason and effective timestamp.
- Historical receipt events and supplier price records remain in their original currencies and are never rewritten. The current base currency setting is effective-dated; earlier valuation events retain their original currency.
- Stock-writing operations and currency changes share a settings-row lock acquired before ingredient locks, preventing a concurrent receipt/count/transfer from committing against a stale base currency.


## Evidence-backed count-gain valuation workflow
- A positive physical-count gain remains unvalued until a Manager supplies documented cost evidence. The Manager confirms the exact live on-hand quantity and supplies the source currency, source amount, reference and reason.
- If the evidence is in the current base currency, the application records an exact 1:1 identity rate. Foreign-currency evidence requires a positive Manager-entered rate, rate date and source note. No automatic FX lookup is used.
- The evidence value applies only to the positive quantity difference between the existing known-valued quantity and the live physical quantity. The previous valued quantity and its historical moving average are not rewritten; the new evidence amount is added to the existing inventory value and the resulting quantity becomes synchronized.
- The endpoint rejects stale quantity confirmation, no positive unvalued quantity, missing prior valuation, non-valued prior state, or an evidence amount that cannot be represented safely. Existing opening valuation remains the route for stock with no prior valuation record.


## Location-based theoretical recipe cost estimate
- Cost estimates use the latest append-only recipe version for each menu item and a Manager-selected inventory location.
- Each recipe line is multiplied by that ingredient's current moving-weighted-average unit cost at the selected location. All line values must be in the current base currency and their valuation quantities must exactly match the movement ledger.
- A batch total and per-menu-unit estimate are returned only when every recipe line is valued and synchronized. If any line is unvalued, out of sync or has no usable average unit cost, the total is null and the response identifies the missing line(s) and coverage percentage.
- Menu items without a recipe are explicitly marked NO_RECIPE. Estimates use the current recipe and current valuation; they are not historical COGS for prior orders.
- This report does not deduct stock, allocate recipe cost to sales, calculate COGS, margin or profit, or imply that stock on hand is sufficient to produce a full batch.


## Delivery note — location-based recipe cost estimate
- Backend PR #59 implements the Manager-only location-based theoretical recipe cost endpoint. It uses the latest recipe version and current synchronized moving-average ingredient costs; totals are withheld if any line is unvalued or out of sync.
- It does not allocate ingredient cost to historical sales, deduct stock, or calculate COGS, margin or profit.


## Recipe line source-location policy
- Each new recipe ingredient line can identify the stock location from which that ingredient is expected to be issued. The location is part of the immutable recipe version and therefore follows the recipe snapshot attached to newly placed orders.
- Existing recipe versions remain unassigned; no location is guessed or backfilled. The theoretical cost report uses an explicitly selected fallback location only for legacy lines without a saved source location.
- This mapping is groundwork only. It does not deduct stock, create sale issues, or calculate actual COGS. A later order-completion issue must validate the exact recipe snapshot, source location, available stock, idempotency and moving-average valuation before posting.


## Delivery note — recipe line source locations
- Backend PR #61 adds optional source-location assignment to immutable recipe ingredient lines and uses it for theoretical cost estimates. Existing recipe versions remain unassigned; no location is inferred.
- This is groundwork only. Sale-related stock issue and actual COGS remain a separate increment.


## Sale issues and actual COGS policy
- Sale consumption is posted only at order completion, from the immutable recipe snapshot attached to each order item. Each recipe line must have an explicit source stock location.
- Requirements are aggregated by ingredient/location and converted to the ingredient's canonical base unit using the saved recipe batch yield. No fallback location is used for sales consumption.
- The service preflights all lines before posting any stock movement. It requires sufficient on-hand stock and a synchronized, valued moving-average balance in the current base currency at every source location.
- If any line is missing a recipe/location, lacks stock, or lacks synchronized valuation, the order still completes and is marked PENDING. No line is deducted and no COGS total is shown. Recoverable stock/valuation blockers can be retried by a Manager after correction; missing recipe/location snapshots cannot.
- If all lines pass, one SALE_ISSUE stock movement and valuation event per ingredient/location are committed in the same transaction as order completion. The order stores the sum of issue values as actual ingredient COGS in the current base currency.
- Existing completed orders remain NOT_ASSESSED; no historical stock issue or cost is backfilled. This is actual recipe-based ingredient issue cost, not full profit or statutory accounts. Waste, packaging, labor, discounts, tax and other overhead are not included.


## Delivery note — order completion consumption (backend PR #63)
- Backend PR #63 implements all-or-nothing recipe-based sale issues during order completion, persists actual ingredient COGS on the order, and provides a Manager-only retry for recoverable pending costing.
- COGS amounts are restricted to Manager order responses. Existing completed orders remain NOT_ASSESSED; no historic stock is deducted or backfilled.
