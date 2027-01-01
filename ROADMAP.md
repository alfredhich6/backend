# AI Café Backend Roadmap

## Guardrails
- Spring Boot and PostgreSQL are authoritative for authentication, roles, validation, and business rules.
- Keep public customer routes separate from authenticated staff and Manager routes.
- Never trust forwarded client-IP headers for initial setup unless a trusted proxy boundary is explicitly configured.
- Never log passwords, password hashes, session identifiers, or setup secrets.

## Foundation and first-run setup
- [x] Spring Boot API, PostgreSQL configuration, and Flyway schema.
- [x] Public menu reads and customer order submission/receipt lookup.
- [x] Staff-user model, server-assigned roles, BCrypt password hashing.
- [x] Atomic one-time initial Manager setup, loopback-only, session authentication and CSRF.
- [x] CI compilation and PostgreSQL integration verification.

## Manager staff administration
- [x] Manager-only staff listing, creation, role assignment, activation/deactivation.
- [x] Response DTOs omit password hashes.
- [x] Prevent self-deactivation/self-demotion and removal/demotion of the last active Manager.
- [x] Re-check active state and role against PostgreSQL on each staff API request.
- [x] PostgreSQL integration tests pass in CI.

## Manager menu administration
- [x] Manager-only category listing, creation, editing, sort order, and activation/deactivation.
- [x] Manager-only menu item listing, creation, editing, and availability controls.
- [x] Validate price precision, required fields, text lengths, and active category assignment.
- [x] Public menu filters out unavailable items and inactive categories.
- [x] PostgreSQL-backed CI and integration tests passed before merge.

## Staff order and kitchen workflow
- [x] Staff/Manager order queue with status filtering and oldest-first ordering.
- [x] Enforce valid order transitions and cancellation rules on the server.
- [x] Keep public order lookup read-only and customer totals server-calculated.
- [x] PostgreSQL integration tests for authorization, status transitions, and queue output.

## Tables and operations
- [x] Persisted tables with seating capacity and AVAILABLE/OCCUPIED/RESERVED status.
- [x] Active dine-in order assignment, automatic OCCUPIED state, and safe release rules.
- [x] Staff dashboard aggregates for order totals, queue, status breakdown, and table occupancy.

## Café profile settings
- [x] Flyway V8 singleton café profile row with safe default branding.
- [x] Public profile read endpoint for customer-facing branding and contact details.
- [x] Manager-only profile read/update endpoints with field validation and CSRF.
- [x] PostgreSQL integration tests for public access, Manager authorization, persistence, and invalid input.

## Next operational work
- [ ] Back up production database before applying pending migrations, including V8.
- [ ] Deploy and verify profile endpoints and the frontend Settings workflow.
- [ ] Verify Tables workflow against deployed API, including V7 dine-in assignment.
- [ ] Add audit events for security-sensitive Manager actions.
- [ ] Add API contract and end-to-end tests for real frontend workflows.
- [ ] Add backup/restore, migration, session secret rotation, and production deployment documentation.

## First-run Manager procedure
1. Installer provisions PostgreSQL and configures JDBC URL, database username/password, backend port, allowed frontend origins, and HTTPS/session settings. No default Manager credentials are shipped.
2. Keep `/api/v1/setup/**` blocked at the public reverse proxy. The backend accepts initial setup only from loopback socket peers.
3. On the café PC, open the frontend setup page against the local backend. For a remote server, use an SSH local port-forward to the backend's loopback-bound port.
4. Frontend reads `GET /api/v1/setup/status`, obtains a CSRF token from `GET /api/v1/security/csrf`, and submits the owner's chosen username/password to `POST /api/v1/setup/manager`.
5. Backend validates the socket peer, CSRF token, input, and setup state; PostgreSQL transaction locking and database constraints prevent concurrent initial Managers.
6. Owner signs in through normal session login. Setup status becomes false permanently; upgrades/restarts must not reset the setup marker.
7. For lost credentials, use a separately authenticated recovery process; never reopen initial setup or ship a recovery backdoor.

## Security assumptions
- Setup security uses the backend-observed socket peer, not request headers. Reverse proxies must not expose setup routes.
- Browser state-changing requests require CSRF; session cookies must be Secure over HTTPS and SameSite-appropriate.
- The database setup marker and unique username index must be retained by migrations.


## Inventory valuation — moving weighted average (staged implementation)
- [x] Add effective-dated costing settings: method `MOVING_WEIGHTED_AVERAGE`, initial base currency EUR, and append-only valuation events/state (backend PR #46).
- [x] Maintain valuation per ingredient and stock location; use decimal-safe arithmetic and serialized ingredient-level stock writes (backend PR #46).
- [x] Add Manager-controlled opening valuation for existing on-hand quantities. Existing unpriced stock remains explicitly unvalued until evidenced opening value is entered (backend PR #46).
- [x] Integrate priced supplier receipts with moving-average updates and manual foreign-currency rates (backend PR #47).
- [x] Apply weighted-average rules to waste/issues, transfers, and physical counts (backend PR #48). Count gains without cost evidence remain unvalued and expose an OUT_OF_SYNC balance until a later verified count reconciles it.
- [x] Add controlled, effective-dated base-currency revaluation (backend PR #50). Manager-entered rate/date/source/reason; atomically convert synchronized valued balances; block if on-hand stock is unvalued or out of sync; preserve all historical receipt currencies and valuation snapshots.
- [x] Add Manager Inventory UI and audit/drill-down (frontend PR #67; CI passed). Do not claim tax-adjusted landed cost, recipe cost, COGS, margin or profit until the required source data/workflows exist.
- Policy: `docs/INVENTORY_MOVING_WEIGHTED_AVERAGE.md`. Historical receipts without prices remain unvalued; no automatic FX lookup or inferred costs.


## Remaining inventory costing work
- [x] Complete controlled, effective-dated base-currency revaluation (backend PR #50).
- [x] Add evidenced valuation adjustments for previously unvalued stock/count gains where required (backend PR #56).
- [x] Implement recipe-based order stock issues and actual ingredient COGS with explicit partial coverage and estimated shortage cost where a reliable positive moving average exists (backend PRs #63, #68 and #69). Contribution margin/net profit remains deferred until revenue, discount/refund/tax/tip and currency semantics are complete.


## Evidence-backed count-gain valuation
- [x] Allow a Manager to attach documented cost evidence to additional stock found during a count, valuing only the unvalued quantity difference and preserving the existing moving average (backend PR #56).
- [x] Add the corresponding Manager Inventory form and audit display (frontend PR #70; CI passed).


## Recipe cost estimates by stock location
- [x] Add a Manager-only recipe cost estimate using the latest recipe version and current moving weighted average for a selected inventory location (backend PR #59).
- [x] Show total batch and per-menu-unit cost only when all recipe lines have synchronized valued stock; otherwise show missing-cost coverage without inventing a total.
- [x] Keep theoretical recipe estimates distinct from actual sale consumption; actual order-to-stock location issues and COGS are implemented using recipe source-location snapshots.


## Recipe ingredient source locations
- [x] Assign an active stock location to each ingredient line in new recipe versions, preserving old unassigned recipe versions (backend PR #61).
- [x] Use each line's assigned location for theoretical recipe cost; preserve explicit legacy handling for older unassigned recipes.
- [x] Use the immutable recipe/location snapshot as the source for order-completion stock issue and actual COGS.


## Actual sale consumption and COGS
- [x] At order completion, calculate required ingredient quantities from the immutable recipe snapshot and assigned source locations.
- [x] Process each recipe-tracked ingredient/location independently; issue available physical stock without going negative, even when other sold items lack recipes or a stock line is short.
- [x] Keep order completion independent from inventory readiness; use PARTIALLY_COSTED for missing recipes, shortages or unknown valuation, and reserve PENDING for recoverable processing failures.
- [x] Persist order-level COGS for valued issued quantities and explicitly estimated shortages when a reliable pre-issue average exists; do not fabricate stock movements or asset value.
- [x] Add Manager-only retry for recoverable pending costing after stock/valuation correction.
- [x] Add a Manager-only actual ingredient COGS report by date/currency with coverage and order-level drill-down, including PARTIALLY_COSTED orders.
- [ ] Add contribution margin only after revenue allocation, discounts/refunds/tax treatment and complete cost attribution are supported.


## Actual COGS reporting
- [x] Add Manager Finance reporting for posted recipe-based ingredient COGS, grouped by business date and currency, with pending/not-assessed coverage and order-level drill-down.
- [ ] Add contribution margin only after revenue allocation, discounts/refunds/tax treatment and complete cost attribution are supported.


## Inventory independence from Purchasing

- [x] Add a supplier-independent manual stock receipt API using ingredient, location, quantity and optional documented total value in the current base currency.
- [x] Reuse the stock movement ledger and moving weighted-average valuation; do not infer a cost when the receipt value is omitted.
- [x] Add integration tests for priced/unpriced manual receipts, weighted-average blending and idempotent retries.
- [x] Merge the matching frontend workflow and verify both repositories' CI (backend PR #67; frontend PR #82; CI passed).
- [ ] Complete local Windows SQLite testing of Inventory alone before marking Inventory complete.
- [ ] After the optional Purchasing module is implemented, test supplier-linked receipts flowing into Inventory and test Purchasing's own workflows independently.


## Partial recipe costing and shortages
- [x] Issue each sold item's recipe independently when another item has no recipe snapshot.
- [x] Issue only available stock when a recipe requirement exceeds on-hand quantity; never create negative stock.
- [x] Record shortage quantities without creating negative stock; when a positive synchronized valued balance exists, include the shortage's estimated cost in partial order COGS using the pre-issue moving weighted-average cost, with an explicit estimate note. If no reliable positive-stock average exists, leave the shortage unvalued.
- [x] Keep physical stock movements accurate when available stock is unvalued; exclude unknown cost from COGS and expose valuation reconciliation.
- [x] Distinguish PARTIALLY_COSTED orders from fully POSTED, PENDING and NOT_ASSESSED in the API and Finance overview.
- [x] Pass backend CI and frontend CI (backend PR #68, run #52764259054; frontend PR #86, run #52764174217).
- [ ] Verify the scenarios against the local Windows SQLite database.


## Inventory planned development — implementation complete (2026-12-31)

All currently planned Inventory coding is implemented and merged. The remaining Inventory completion gate is local Windows SQLite end-to-end verification, not another planned feature branch.

- [x] Supplier-independent manual receipts with optional documented total value; unknown cost remains unvalued.
- [x] Ingredient/location stock ledger, transfers, waste, counts and controlled adjustments.
- [x] Moving weighted-average valuation, opening valuation, receipt FX provenance, evidence-backed count-gain valuation, and controlled base-currency revaluation.
- [x] Versioned recipes with canonical units and source stock locations; theoretical recipe cost estimates by location.
- [x] Completed-order recipe stock issue and COGS, including partial item-level coverage and estimated cost for shortages when a reliable positive valued average exists.
- [x] Finance COGS reporting with status/coverage, order drill-down and filtered CSV support (frontend PR #86; backend reporting already merged).
- [x] Inventory workspace does not depend on supplier or Purchasing APIs (backend PR #67; frontend PR #82).
- [x] Backend and frontend CI passed on the implementation PRs. Latest shortage-estimate backend PR #69 passed exact-head CI and merged.
- [ ] Local Windows SQLite scenario and migration checks. This is intentionally a user-run verification step.
- [ ] After optional Purchasing is delivered, verify both Purchasing-to-Inventory integration and Purchasing independently.
- Contribution margin and net profit are explicitly outside Inventory completion: sales currency and transaction-level discounts/refunds/tax/tips are not yet sufficiently defined for a safe combined metric.


## Purchasing module — staged delivery
- [x] Reuse the existing Finance supplier directory rather than create a duplicate supplier master.
- [ ] Purchase orders: draft creation/editing, supplier selection, free-description lines, currency and totals, submit and reasoned cancellation. Initial backend implementation is on feature/purchasing-purchase-orders; CI/review pending.
- [ ] Delivery receiving: full and partial receipts, outstanding quantities, duplicate/retry protection and auditable receiving history.
- [ ] Optional Inventory linkage: map received lines to purchase packs/ingredients and locations; only then create receipt movements and update moving weighted-average valuation.
- [ ] Supplier invoices: invoice references, invoice totals, due dates, matching to ordered/received quantities and discrepancy handling.
- [ ] Purchase history, supplier performance and accounts-payable views.
- [ ] Verify Purchasing independently with Inventory unconfigured, then verify supplier-linked receiving into Inventory without duplicate stock movements or valuation updates.


## Purchasing delivery receiving — next increment
- [x] Add immutable purchase delivery receipt and receipt-line records.
- [x] Support partial and final deliveries against submitted purchase-order lines.
- [x] Track cumulative received and outstanding quantities and derive receiving completion.
- [x] Prevent over-receiving and protect concurrent receipt writes with order-level locking.
- [x] Add idempotent request keys and immutable receiving history.
- [x] Keep receiving independent of Inventory; do not create stock movements in this increment.
- [ ] Pass backend CI and merge after exact-head checks.
- [ ] Add the Manager receiving UI and verify partial/final receipt workflows.
- [ ] In a later increment, optionally map received order lines to Inventory ingredients/purchase packs and locations, then create exactly-once receipt movements using the existing moving weighted-average valuation service.


## Purchasing-to-Inventory receipt integration
- [x] Add optional purchase-order line mapping to a supplier-specific Inventory purchase pack and stock location (backend PR #73; CI passed and merged).
- [x] Add supplier purchase-pack creation in the Purchasing workspace (frontend PR #98; CI passed and merged).
- [x] After a mapped delivery receipt commits, post its physical quantity exactly once to the Inventory stock ledger using a deterministic operation ID.
- [x] Convert order-line units to ingredient base units and apply documented actual receipt unit cost (never the planned PO price) to moving weighted-average valuation when the current valuation is synchronized.
- [x] Require documented FX rate/date/source for foreign-currency valuation; never infer exchange rates.
- [x] Preserve supplier delivery records if Inventory posting fails; expose per-line status and note, and allow safe retry.
- [x] Block delayed backdated valuation after later stock movements; require confirmed-on-hand cost evidence instead.
- [ ] Pass exact-head CI after documentation changes, merge backend PR #74 and frontend PR #99, then verify both workflows on local Windows SQLite.


## Supplier invoices and three-way matching
- [x] Add supplier invoice draft creation and editing against submitted purchase orders.
- [x] Record invoice number/date/due date, explicit tax amount and actual invoice line quantities/prices.
- [x] Calculate subtotal and total server-side; do not estimate tax or exchange rates.
- [x] Match cumulative invoiced quantities against ordered and received quantities.
- [x] Flag unit-price mismatches and over-billing as discrepancies.
- [x] Show pending receipt status when invoice quantity is higher than delivery quantity but not higher than ordered quantity.
- [x] Refresh pending receipt matches as additional deliveries arrive.
- [x] Protect recorded invoices from editing/voiding and enforce case-insensitive supplier invoice number uniqueness.
- [ ] Pass exact-head CI after documentation changes, merge backend PR #75 and frontend PR #100.
- [ ] Local verification on Windows SQLite before supplier credits and payment allocation.


## Supplier payments and accounts payable
- [ ] Record supplier payments against recorded invoices, including partial payments and one payment allocated across multiple invoices for the same supplier/currency.
- [ ] Enforce outstanding-balance limits after supplier credits and previous payments; protect retry safety with idempotency keys.
- [ ] Display payment history and paid/outstanding amounts on invoice records.
- [ ] Add accounts-payable aging by currency with due-date buckets and explicit no-due-date / supplier-credit balances.
- [ ] Pass backend and frontend exact-head CI, then merge both PRs.
- [ ] Locally test partial and final payments, multi-invoice allocation, duplicate request retries, overpayment prevention and aging buckets on Windows SQLite.


## Supplier payments and accounts payable
- [x] Record immutable supplier payments allocated to one or more recorded invoices for one supplier and currency.
- [x] Support partial payments and prevent allocations above the remaining invoice balance after credits and prior payments.
- [x] Protect payment retries with idempotency keys and payload fingerprints.
- [x] Expose paid and outstanding amounts on supplier invoice APIs.
- [x] Add currency-separated accounts-payable aging, including no-due-date invoices and supplier credit balances.
- [x] Pass backend exact-head CI and merge backend PR #77 (merge commit `30af8b4`).
- [ ] Verify on local Windows SQLite: partial/final payments, multi-invoice allocation, retry safety, overpayment protection and aging buckets.

## Supplier purchase history and performance
- [ ] Add searchable purchase history across orders, delivery receipts, supplier invoices, credits and payments.
- [ ] Add supplier performance metrics for delivery completion, on-time rate, average lead time and invoice matching.
- [ ] Show invoiced, credited, net, paid and outstanding totals grouped by currency without FX inference.
- [ ] Pass backend CI and merge after exact-head checks.
- [ ] Verify history filters and supplier performance metrics on local Windows SQLite.


## Purchasing receipt cost evidence — reliability hardening (2026-12-31)
- [x] Record actual unit cost per delivered line separately from the Purchase Order's planned unit price.
- [x] Keep physical receipt posting independent of cost evidence; unknown cost remains unvalued.
- [x] Allow retry to add missing actual cost and documented FX evidence without repeating the stock movement.
- [x] Prevent silent replacement of an already recorded actual receipt cost during retry.
- [x] Add forward-only PostgreSQL V35 and SQLite V29 migrations and integration tests for differing PO/actual prices and missing-cost recovery.
- [ ] Verify Inventory posting exception recovery with an integration test and confirm retry safety after failure.
- [ ] Pass exact-head CI and complete local Windows SQLite end-to-end testing.

## Finance milestone: Discounts and refunds — implementation complete (2026-12-31)
- [x] Keep navigation unchanged: discount APIs are attached to existing Orders endpoints; Finance reporting remains in the existing Finance workspace.
- [x] Support order-level and item-level fixed-amount and percentage discounts, with decimal-safe rounding and server-side validation.
- [x] Require active Manager authorization; record actor, timestamp, reason, input, applied amount and before/after amounts.
- [x] Preserve original subtotal and expose discounts separately from payable total; apply discounts before completion only.
- [x] Add append-only full/partial refund records for completed paid orders; cumulative refunds cannot exceed amount collected.
- [x] Do not automatically restore inventory or reverse ingredient COGS on refund; physical returns require a separate auditable Inventory movement.
- [x] Separate gross subtotal, discounts, net sales, collected tenders and refunds in Finance reporting.
- [x] Add request idempotency and payload fingerprints for safe retries; changed-payload key reuse is rejected.
- [x] Add auditable pre-completion discount reversals as compensating rows; preserve originals and permit at most one reversal per original discount.
- [x] Keep discounts/refunds independent of optional Inventory and Purchasing services.
- [x] Backend PRs #82, #83 and #84 merged; post-merge CI passed. Local Windows SQLite/browser verification remains outstanding.

## Finance discount/refund retry safety — implementation complete
- Discount and refund requests carry a caller-generated UUID and a SHA-256 fingerprint of normalized operation details.
- Exact retries return the existing order state without duplicating ledger rows. Reusing a key for another order or changed details returns HTTP 409.
- Existing rows are backfilled with record IDs; PostgreSQL V37 and SQLite V31 add idempotency columns and unique indexes.
- Frontend retains the request UUID after a failed submission and clears it only after success or payload changes.
- Integration tests cover repeated requests and same-key payload conflicts. Backend PR #83 and frontend PR #109 merged; CI passed. Local SQLite/browser verification remains outstanding.

## Auditable discount reversals — implementation complete
- Managers can reverse an original order/item discount before completion. Reversals are compensating audit rows; original discounts are never edited or deleted.
- Each original discount can be reversed at most once. Reversal requests have their own idempotency key and payload fingerprint; identical retries return the existing order state, while changed-payload reuse is rejected.
- Reversal history records the original discount reference, actor, timestamp, reason, and before/after amounts. PostgreSQL V38 and SQLite V32 add the reversal link and unique constraint.
- Backend PR #84 and frontend PR #110 merged; exact-head and post-merge CI passed. Local SQLite/browser verification remains outstanding.

## Finance milestone update — Discounts and Refunds complete (2026-12-31)

This update supersedes earlier entries in this document that describe discount/refund retry protection or discount reversals as in progress or pending.

- [x] Manager-authorized order-level and item-level fixed/percentage discounts, reason capture, decimal-safe validation, and immutable audit history.
- [x] Append-only partial/full refunds for completed paid orders, capped at the amount actually collected; refunds do not automatically restore stock or reverse ingredient COGS.
- [x] Finance reporting separates gross subtotal, discounts, net sales after discounts, and refund activity.
- [x] Discount/refund retries are idempotent: the same request ID and payload do not duplicate a financial event; changed-payload reuse is rejected.
- [x] Auditable discount reversals are compensating records linked to the original discount. Original records remain intact; each discount can be reversed at most once and only before completion.
- [x] Backend PRs #82, #83, #84 and frontend PRs #108, #109, #110 are merged to main.
- [x] Post-merge backend CI passed on commit `db934692efe1bf8dae70c07afbf3073021b8c636`; frontend build and GitHub Pages deployment passed on commit `a8bfc883425819dd0e6991c495afb4baf8a7d066`.
- [ ] Local Windows SQLite and browser workflow verification is intentionally deferred to the owner's later test session. Do not mark local verification complete until the owner reports the results.

**Next Finance development milestone:** Tax and Tips. Keep tax configuration optional and distinguish not configured/not assessed from a genuine zero rate. Preserve explicit tax/tip amounts and currency; do not infer statutory rates or rewrite historical transactions.


## Tax and Tips — implementation in progress (2026-12-31)

- Add Manager-controlled optional café-wide tax configuration with a named rate, explicit 0% support, and inclusive/exclusive menu-price treatment. No statutory rate is assumed.
- Snapshot tax configuration on each new order. Later configuration changes must not rewrite existing orders.
- Recalculate order tax and payable total after discounts and auditable discount reversals, using decimal-safe arithmetic.
- Record tips separately during the existing paid order-completion interaction; tender amount must equal the payable order total plus the tip. Unpaid completions cannot record tips.
- Allocate partial refunds proportionally across sales, tax and tips, and report tax/tip refunds separately.
- Keep orders operational when tax is not configured; expose NOT CONFIGURED separately from an assessed 0% rate.
- Initial implementation supports one café-wide rate for all menu items. Multiple tax classes and per-item/category rates remain a future extension.
- Backend PR #86 contains the API, schema, order snapshots, tip recording, refund allocation and integration tests. Frontend branch adds the Manager Finance tax settings panel, tip capture and separate tax/tip reporting display.
- Automated CI and final review are pending. Local Windows SQLite/browser testing is intentionally deferred until the owner requests the local test checklist.


## Tax and Tips — initial implementation merged (2026-12-31)

- Backend PR #86 merged to `main` as `bd57916e0121289609e7d0f79861cf5d9c4b0214`; frontend PR #112 merged to `main` as `1cd947a5b4050ef6b1b8b143eb887d35421eca4f`.
- Exact-head pre-merge CI passed in both repositories. Frontend post-merge GitHub Pages build/deployment passed. Backend post-merge CI run #52979810884 was still in progress at the time of this update.
- Implemented optional Manager-controlled café-wide tax configuration, inclusive/exclusive price treatment, explicit 0% support, and immutable per-order tax snapshots.
- New orders use the tax configuration active at order creation; changing settings does not rewrite existing orders. Discounts and reversals recalculate the tax and payable total.
- Tips are recorded separately during paid order completion. Tender amount must equal order total plus tip; unpaid completion cannot record a tip.
- Partial refunds allocate their tax and tip components proportionally; Finance reports tax, tips, tax refunds and tip refunds separately.
- Tax remains unconfigured by default; no statutory rate is assumed. The first release applies one café-wide rate to all menu items. Multiple tax classes and per-item/category rates remain future enhancement work.
- Local Windows SQLite and browser verification is intentionally deferred. Do not mark those scenarios locally tested until the owner reports results.


## Finance milestone — Tax and Tips complete (2026-12-31)

- Backend PR #86 and frontend PR #112 implemented optional café-wide tax configuration, inclusive/exclusive pricing, per-order tax snapshots, paid-order tip capture and separate tax/tip refund reporting.
- Backend PR #87 and frontend PR #113 corrected tax-assessment reporting: an unconfigured tax rate is not treated as an assessed 0% rate or described as tax-excluded net sales.
- All four PRs are merged to main. Backend post-merge CI passed on `2f8041f3803009b5bd7fa3adf98083136faef023` (run 52981440238); frontend post-merge build/deployment passed on `e25b881fe3f65fc4d58fc28b830844d27925964a` (run 52981455989).
- Local Windows SQLite/browser verification remains deferred.

## Finance milestone — Profitability Reporting (in progress, 2026-12-31)

- Backend PR #88 and frontend PR #114 add aggregate ingredient contribution reporting inside the existing Finance workspace; no new sidebar item.
- Sales currency is captured immutably on new orders. PostgreSQL V40 and SQLite V34 backfill historical order currency from the audited base-currency change timeline and current settings.
- Report sales after discounts, tax and refunds, recorded ingredient COGS by its actual currency, and fully costed order coverage. Refunds are attributed to the original order currency and included by refund-recorded date.
- Ingredient contribution is calculated only when tax is assessed for all relevant sales/refunds, every completed order is fully costed, currency history is consistent, and sales and COGS currencies match. No FX is inferred.
- The metric is ingredient contribution, not net profit; operating expenses, labour, rent and overheads are not deducted.
- Per-item/per-category contribution is intentionally not claimed because current COGS is recorded at order level and cannot safely be allocated to individual menu lines.
- Automated CI is in progress. Local Windows SQLite/browser verification is intentionally deferred.


## Finance milestone — Profitability Reporting merged (2026-12-31)

- Backend PR #88 merged to `main` as `38fe0c39de8d70695d38bc03c0f9de88556f8303`; frontend PR #114 merged as `26fbd53510eec3c200db73e9da78fd1cd74db6dc`.
- Exact-head pre-merge CI passed: backend run 52983457314 and frontend run 52983010168. Frontend post-merge build and GitHub Pages deployment passed in run 52983824901. Backend post-merge CI passed in run 52983810792.
- New orders snapshot the base sales currency under the same settings-row lock used by base-currency changes. PostgreSQL V40 and SQLite V34 backfill existing order currency from the audited currency-change timeline and current base-currency settings.
- Finance now reports net sales after discounts and sales refunds, recorded ingredient COGS by currency, fully costed order coverage, and ingredient contribution by currency.
- Contribution is only calculated when tax/refund tax is assessed, COGS is fully posted, currency history is consistent, and sales currency equals COGS currency. No FX is inferred.
- This is ingredient contribution, not net profit; operating expenses, labour, rent and overheads are not deducted. Per-item/per-category contribution remains deferred because COGS is recorded at order level.
- Local Windows SQLite/browser verification remains deferred.

**Next Finance milestone:** Accounting and Financial Statements. Begin with a controlled general-ledger foundation; do not publish formal statements until opening balances, source mappings, balanced journals, reversals and period controls are reliable.


## Finance milestone — Expenses integration merged (2026-12-31)

- Add a date-range expense report to the existing Finance workspace; do not create a new sidebar item.
- Group expense bills by incurred date, currency and category. Report net, tax and gross amounts, bill counts, current paid-to-date and outstanding balances, and overdue balances.
- Report actual payments separately by payment-recorded date, currency and payment method. A payment made in the selected period is not confused with an expense incurred in that period.
- Keep all totals separated by currency. Do not infer FX rates or combine currencies.
- Keep expense records separate from ingredient contribution because categories may overlap with ingredient COGS. Do not calculate net profit or subtract expenses from COGS in this increment.
- Backend PR #89 merged to main as `a74ae3881a86f6f68d8d09c3d908bb687164416b`; exact-head CI run #52985263139 passed and post-merge backend CI run #52987017332 passed.
- Frontend PR #115 merged to main as `b41d13bf5aed74516f5a0d48dd6f18d248dd3edd`; exact-head CI run #52984897661 passed and post-merge GitHub Pages build/deployment run #52987116856 passed.
- Automated backend and frontend checks passed after merge. Local Windows SQLite/browser verification remains deferred by request.


## Accounting and Financial Statements — Stage A ledger foundation merged (2026-12-31)

- [x] Add PostgreSQL V41 and SQLite V35 migrations for chart of accounts, journal entries and journal lines.
- [x] Add Manager-only account listing, creation and deactivation APIs; preserve historical account references.
- [x] Add balanced journal draft creation, server-side posting validation, and immutable reversal journals with mandatory reasons.
- [x] Enforce one currency per journal, account currency restrictions, unique request IDs and payload fingerprints for idempotent retries.
- [x] Add integration coverage for journal lifecycle, balancing, reversals, authorization and account history.
- [x] Merge backend PR #91 as `670f05b11a5efe6de135c0a93eccfd204b9c5020`; exact-head CI passed on `328a4d00d57285630b79a3a371010a19a418cf18` (run 52991081212).
- [ ] Verify the fresh-install SQLite migration and journal lifecycle locally on Windows; local testing is deferred.
- [ ] Stage B: opening balances and auditable account mappings.
- [ ] Stage C: exactly-once source posting for sales/tenders, Inventory/COGS, Purchasing and expenses.
- [ ] Stage D: period controls and reconciliations.
- [ ] Stage E: Trial Balance, Profit and Loss, and Balance Sheet only after source coverage and reconciliation gates pass.


## Accounting — Stage B opening balances and account mappings merged (2026-12-31)

- [x] Add one evidence-backed opening balance batch per currency, linked to one immediately posted balanced journal.
- [x] Require explicit account debit/credit balances and an Equity offset account when entered balances do not net to zero.
- [x] Protect retries with request IDs/fingerprints; prevent duplicate opening batches for a currency.
- [x] Add append-only effective-dated source-account mapping versions with Manager audit metadata and no backdating.
- [x] Enforce mapping key/account-type compatibility and prevent deactivation of accounts used by current mappings.
- [x] Add mapping history and effective-date resolution APIs.
- [x] Backend PR #93 merged to main as `4f78694c8b21d4fae2eb14c237d7798693a8b79c`; exact-head CI passed on `152fc85a0951bfb238633dcc91c03885c7e8c67e` (run 53007281000) and post-merge CI passed (run 53007754522).
- [x] Frontend Manager controls merged in frontend PR #119 as `d4aacf3b60acfe1e3eaee68f2a5769c922a527dc`; exact-head CI passed on `36b5f4e198797e999b1f5bf9eb9682c0abff0612` (run 53007914654). Post-merge frontend workflow is pending.
- [ ] Local Windows SQLite testing remains deferred.



## Accounting — Stage C1 sales, tenders and refunds backend merged (2026-12-31)

- [x] Add source-posting records with unique source identity, immutable payload fingerprints and append-only attempt history.
- [x] Post completed paid orders to mapped tender clearing accounts and sales revenue; post unpaid completions to receivables.
- [x] Split assessed tax and tips into separate liability lines; post discounts/refunds to contra-revenue accounts.
- [x] Block unassessed-tax orders and missing/inactive/currency-incompatible mappings without blocking the operational order/refund workflow.
- [x] Add Manager source-posting status, attempt history and safe retry endpoints.
- [x] Post each refund as its own balanced journal only after its original sale journal is posted.
- [x] Backend PR #94 merged to main as `67d068f0b33e3cb040700286f838bbfa11c63e66`; exact-head CI passed on `b39ed063a2f4e14b43512def1a44507fda985a21` (run 53009358285). Post-merge CI passed on main commit `20e71978f68a83b1b1d7d9a3970d8ade1a14cf0e` (run 53009924235).
- [ ] Merge Manager UI for source posting exceptions, attempt history and retries.
- [ ] Local Windows SQLite testing remains deferred.
- [ ] Inventory asset/COGS, Purchasing, supplier payments, expenses and cash closeouts remain separate Stage C integrations.



## Accounting — Stage C2a actual inventory sale issues and COGS merged (2026-12-31)

- [x] On completed orders, read immutable `SALE_ISSUE` valuation events and post one balanced journal per order: debit `INGREDIENT_COGS`, credit `INVENTORY_ASSET`.
- [x] Calculate the journal from actual valuation-event value deltas only. Never use order-level COGS totals for this journal because those totals can include estimated shortage costs without a corresponding inventory asset reduction.
- [x] If an order has no valued physical issue, record an EXCLUDED source outcome; estimated shortage cost is not credited against Inventory.
- [x] If either account mapping is missing/inactive/currency-incompatible, record BLOCKED with an append-only attempt and allow Manager retry after correcting mappings. Order completion and physical stock issue remain operational.
- [x] Retry inventory costing after a recoverable PENDING result and automatically post its resulting actual valuation events.
- [x] Add SQLite V38 and PostgreSQL V44 source-type migrations, preserving existing source-posting and attempt history while allowing inventory COGS source events.
- [x] Backend PR #95 merged as `2b628f8f02c7b6ecdef6af91831b6f685ea116c3`; exact-head CI passed on `49e5b1a2b9ac67219c89e1a423627d85c18b5d31` (run 53011817900). Post-merge backend CI passed on main commit `2b628f8f02c7b6ecdef6af91831b6f685ea116c3` (run 53012102811).
- [x] Frontend PR #121 merged as `6006c8d386792aa13e2bcf04ab20c6d6559cbaa6`; exact-head CI passed (run 53011604587) and post-merge frontend workflow passed (run 53011869349).
- [ ] Local Windows SQLite/browser verification remains deferred.
- [ ] Stage C2b: post other valued inventory events (receipts, waste, count adjustments and evidence-backed count gains) with explicit offset mappings. Opening valuation must be represented by the opening-balance batch; transfers must not change total inventory value; base-currency revaluation needs an explicit accounting policy before posting.


## Accounting — Stage C2b Inventory valuation event wiring (in progress, 2027-01-01)

- [x] Add PostgreSQL V45 and SQLite V39 migrations to expand source-posting type constraints while preserving existing sales/refund/COGS posting and attempt history.
- [x] Route valued receipt, waste and stock-count valuation events through the existing Manager-mapped accounting adapter in the same operational transaction.
- [x] Keep SALE_ISSUE events in the separate actual COGS posting adapter; estimated shortage costs are never posted as Inventory Asset reductions.
- [x] Keep transfers and zero-value/non-ledger valuation events out of GL posting.
- [x] Add integration coverage for a priced receipt, duplicate receipt retry, valued waste, and transfer exclusion.
- [ ] Pass backend CI on the exact PR head; resolve failures before merge.
- [ ] Add frontend labels/exception guidance for inventory valuation source events.
- [ ] Local Windows SQLite/browser testing remains deferred.
- [ ] Purchasing invoice/AP settlement, supplier payments and expenses remain later Stage C integrations.



## Purchasing-to-ledger source postings

- [x] Supplier payment postings: debit Supplier Payable and credit the configured Cash/Bank account, using original currency, immutable payment allocations, source-posting attempts and safe Manager retry (backend PR #104 merged).
- [x] Supplier invoice recognition and receipt-clearing reconciliation; recognize only when receipt/cost evidence is sufficient and block unmatched or unsupported cases (backend PR #105 merged).
- [x] Supplier credit-note postings reduce Supplier Payable through an explicit adjustment mapping; physical returns remain separate Inventory movements (backend PR #107 merged).
- [ ] Complete supplier payable reconciliation UI, export and persisted reconciliation history; backend read-only reconciliation API is in implementation.


## Accounting — Stage C3a supplier invoice recognition (in progress, 2027-01-01)

- [x] Record supplier invoices as accounting source events with stable payload fingerprints and append-only attempts.
- [x] Reconcile invoice quantities against FIFO receipt quantities and require the corresponding Inventory receipt valuation and clearing journal to be posted.
- [x] Recognize only when actual receipt unit costs, receipt valuation currency and invoice subtotal agree exactly; debit Inventory Receipt Clearing and credit Supplier Payable without posting Inventory Asset a second time.
- [x] Block drafts, voids, discrepancies, pending/unvalued receipts, foreign-currency mismatches and non-zero tax until explicit tax treatment/mapping is implemented.
- [x] Add Manager retry for blocked supplier invoice postings; later receipts can resolve a previously pending invoice without altering its recorded invoice payload.
- [ ] Add explicit tax treatment and mapped recoverable/non-recoverable tax accounts.
- [x] Add supplier credit-note journals (backend PR #107 merged); [ ] complete supplier payable subledger reconciliation UI, export and persisted reconciliation history.
- [x] Supplier invoice recognition merged in PR #105; exact-head CI #53127573048 and post-merge CI #53127850430 passed. Local SQLite/browser testing remains deferred.


## Accounting — supplier invoice recognition merged (2027-01-01)

- [x] Backend PR #105 merged to `main` as `51671bab88e6fd07feb8ba96f740a2222fd6387d`.
- [x] Exact-head pull-request CI passed (run #53127573048).
- [x] Post-merge `main` CI run #53127850430 passed.
- [x] Supplier invoice recognition is evidence-gated against valued receipt quantities and the already-posted Inventory Receipt Clearing journal; the journal debits receipt clearing and credits Supplier Payable without a second Inventory Asset debit.
- [x] Unsupported non-zero supplier invoice tax, missing/unvalued receipt evidence, currency differences and cost discrepancies remain BLOCKED with safe Manager retry.
- [ ] Local Windows SQLite/browser verification remains deferred.

## Accounting — expense bill and payment postings (implementation branch, 2027-01-01)

- [x] Add immutable source posting events for expense bills and expense payments, with payload fingerprints, append-only attempts and Manager retry through the existing source-posting endpoint.
- [x] Expense bills post debit to a category-specific `EXPENSE_<CATEGORY>` mapping when present, otherwise the configured `OPERATING_EXPENSES` mapping; credit `EXPENSE_PAYABLE`.
- [x] Expense payments post debit `EXPENSE_PAYABLE` and credit the mapped cash/card/bank/other clearing account. A payment cannot post until its bill journal is POSTED.
- [x] Missing mappings produce BLOCKED source events without preventing operational expense entry; retry is idempotent.
- [x] Non-zero expense tax remains BLOCKED until explicit recoverable/non-recoverable tax treatment and mapped accounts are implemented.
- [x] Backend PR #106 merged to `main` as `3ba2e65dafc617fa7506e9af560d03d89008f813`; exact-head CI #53128540235 and post-merge CI #53139397622 passed.
- [ ] Local SQLite/browser verification remains deferred.


## Accounting — supplier credit-note journals (implementation branch, 2027-01-01)

- [x] Recording a supplier credit note creates an idempotent `SUPPLIER_CREDIT_NOTE` / `CREDIT_NOTE` source event.
- [x] Credit-note journals require the related supplier invoice journal to be POSTED and the supplier/currency linkage to match.
- [x] Supported tax-free credit notes debit `SUPPLIER_PAYABLE` and credit the explicitly mapped `SUPPLIER_CREDIT_NOTE_ADJUSTMENT` account.
- [x] Missing mappings or missing invoice recognition remain BLOCKED with Manager retry; non-zero tax remains blocked pending explicit tax treatment.
- [x] No automatic inventory reversal is made for credited quantities. Any physical return must be recorded as a separate inventory movement with its own valuation/accounting evidence.
- [x] PostgreSQL and SQLite source-type migrations and an integration test for blocked-then-retried posting/idempotency are included.
- [ ] Exact-head CI, review and merge pending.
- [ ] Local SQLite/browser verification remains deferred.


## Accounting — supplier payable reconciliation (backend implementation in progress, 2027-01-01)

- [x] Add a Manager-authenticated, read-only as-of reconciliation endpoint at `GET /api/v1/staff/finance/accounting/payables/reconciliation`.
- [x] Calculate the supplier subledger from POSTED supplier invoice, credit-note and payment source events only; expose missing/BLOCKED source postings separately.
- [x] Calculate the GL liability balance as credits less debits on the historically effective `SUPPLIER_PAYABLE` mapped account, preserving currency separation.
- [x] Report supplier-level posted balances, per-currency subledger/GL totals, differences and explicit UNMAPPED / RECONCILED / DIFFERENCE states.
- [x] Add integration coverage for a supplier invoice and credit note reconciling to the posted control account.
- [ ] Run exact-head backend CI, review edge cases and merge only after CI passes.
- [ ] Add Manager Finance UI, reconciliation history and export after the API contract is verified.
- [ ] Local Windows SQLite/browser testing remains deferred.


## Accounting — supplier payable reconciliation history (implementation in progress, 2027-01-01)

- [x] Persist an immutable JSON snapshot of the full as-of reconciliation result, including currency totals, supplier balances, pending source postings and accounting-basis explanation.
- [x] Store capture date, capture timestamp and authenticated actor separately from the frozen result.
- [x] Add history listing (latest 100 captures) and snapshot detail retrieval; reading a snapshot deserializes its stored result and does not recalculate against current ledger data.
- [x] Add PostgreSQL V49 and SQLite V43 migrations for the snapshot table and capture-time index.
- [x] Add integration coverage for capture, history listing, detail retrieval and missing snapshot handling.
- [ ] Exact-head backend CI and review pending.
- [ ] Frontend history UI and CSV export remain outstanding.
- [ ] Local Windows SQLite/browser testing remains deferred.


## Accounting — payable reconciliation edge-case coverage (in progress, 2027-01-01)

- [x] Add integration coverage proving EUR and USD balances remain separate with no combined total.
- [x] Add integration coverage proving each posted journal is compared against the SUPPLIER_PAYABLE mapping effective on that journal's effective date.
- [ ] Verify date cutoffs, missing mappings and manual journal differences through further focused tests.
- [ ] Exact-head CI pending; local Windows SQLite verification remains deferred.

- Expanded reconciliation integration coverage: mapping versions are created prospectively (the API correctly rejects backdated changes), with journals before/after the effective-date boundary; added explicit UNMAPPED liability and manual-journal DIFFERENCE scenarios.


## Accounting — controlled Trial Balance foundation (backend implementation in progress, 2027-01-01)

- Added a Manager-only as-of-date Trial Balance endpoint over POSTED general-ledger journals. Drafts and later-effective entries are excluded.
- Account balances are netted to debit or credit side and grouped by currency; no FX conversion or cross-currency totals are produced.
- Each currency reports posted journal count, debit/credit balance totals, difference and a balanced indicator. The accounting-basis text explicitly states that this is a posted-ledger view and does not certify complete operational source mapping or statutory statements.
- Added integration coverage for EUR/USD separation, balanced totals, exclusion of drafts and future-effective journals. Exact-head CI and frontend presentation remain pending; local SQLite/browser verification is deferred.


## Accounting — controlled Trial Balance foundation (merged, 2027-01-01)

- [x] Add Manager-only as-of-date Trial Balance over POSTED general-ledger journals; drafts and later-effective entries are excluded.
- [x] Net each account to debit or credit balance and group results by currency without FX conversion or cross-currency totals.
- [x] Return posted journal count, account rows, debit/credit totals, difference, balanced indicator and explicit posted-ledger coverage limitation.
- [x] Add integration coverage for EUR/USD separation, balanced totals, draft exclusion and future-effective cutoff.
- [x] Backend PR #112 merged to `main` as `cbc1d82f012ff70243013704fc1ebdea39d6b34f`; exact-head CI run #53143535747 passed. Post-merge CI run #53144096964 is running.
- [ ] Local Windows SQLite/browser verification remains deferred.

**Next accounting gate:** continue strengthening source-posting completeness and reconciliations. Do not publish formal P&L, Balance Sheet or Cash Flow statements until operational source coverage, mappings, tax treatment, currency policy and period controls are sufficient.


## Accounting — explicit expense-bill tax treatment (implementation in progress, 2027-01-01)

- [x] Persist the manager-recorded tax treatment on each expense bill; historical rows default to NONE without changing their stored tax amount.
- [x] Support NONE, RECOVERABLE and NON_RECOVERABLE. Tax-bearing bills without an explicit choice remain BLOCKED; the system does not infer tax recoverability.
- [x] For RECOVERABLE tax, debit the expense net amount and a separately mapped recoverable purchase-tax asset; credit the payable gross amount.
- [x] For NON_RECOVERABLE tax, include tax in the expense debit; credit the payable gross amount.
- [x] Add the effective-dated `PURCHASE_TAX_RECOVERABLE` asset mapping key.
- [x] Add PostgreSQL V50 and SQLite V44 migrations.
- [x] Add integration coverage for recoverable, non-recoverable and unspecified tax paths, including journal line amounts.
- [x] Backend PR #115 merged as `3b009b504eb91e67ac1624b2820aae66c577dfb6`; exact-head CI #53144960091 and post-merge CI #53145200443 passed.
- [x] Frontend PR #140 merged as `4f9bd3b09dbdd8346124289368b2da317823c01b`; exact-head CI #53145079630 and Pages deployment #53145235670 passed.
- [ ] Supplier invoice/credit-note tax treatment remains separate follow-up: non-recoverable inventory tax needs item/receipt allocation so Inventory valuation and GL remain aligned.
- [ ] Local Windows SQLite/browser verification remains deferred.

Tax classification must be selected from the supplier document and the café's applicable accounting/tax policy. The application does not determine legal recoverability or calculate statutory rates.


## Accounting — explicit expense-bill tax treatment completed (2027-01-01)

- [x] Backend PR #115 merged to `main` as `3b009b504eb91e67ac1624b2820aae66c577dfb6`; exact-head CI #53144960091 and post-merge CI #53145200443 passed.
- [x] Frontend PR #140 merged to `main` as `4f9bd3b09dbdd8346124289368b2da317823c01b`; exact-head CI #53145079630 and GitHub Pages deployment #53145235670 passed.
- [x] Zero-tax bills use NONE; tax-bearing bills require explicit RECOVERABLE or NON_RECOVERABLE treatment. Recoverable tax uses the effective-dated PURCHASE_TAX_RECOVERABLE asset mapping; non-recoverable tax is included in expense cost.
- [x] Existing bill rows receive NONE without changing historical amounts; legacy zero-tax source-posting fingerprints remain compatible.
- [ ] Supplier inventory invoice/credit-note tax remains deferred until non-recoverable tax can be allocated to receipt lines and Inventory valuation without divergence.
- [ ] Local Windows SQLite/browser verification remains deferred.


## Accounting — supplier invoice tax treatment (implementation in progress, 2027-01-01)

- [x] Add an immutable-on-record supplier invoice tax-treatment snapshot: NONE, RECOVERABLE, or NON_RECOVERABLE.
- [x] Migrate PostgreSQL and SQLite schemas; historical zero-tax invoices become NONE and historical tax-bearing invoices remain UNSPECIFIED rather than being guessed.
- [x] Post recoverable supplier invoice tax to the mapped PURCHASE_TAX_RECOVERABLE asset, separate from the inventory receipt clearing and supplier payable.
- [x] Reverse recoverable tax credits against the same mapped tax asset; preserve the original invoice treatment in the credit-note posting fingerprint.
- [x] Keep non-recoverable supplier invoice/credit-note tax blocked until the system can allocate the tax across receipt valuation and stock already consumed under moving weighted-average costing.
- [x] Add integration coverage for recoverable invoice and credit-note tax postings and for the non-recoverable block.
- [ ] Exact-head CI and review pending.
- [ ] Frontend tax treatment selector and credit-note warning pending.
- [ ] Local Windows SQLite migration and browser verification deferred.


## Accounting — non-recoverable supplier tax allocation (implementation in progress, 2027-01-01)

- [x] Allocate invoice-header tax proportionally across matched invoice lines and then across the receipt quantities covered by each invoice line, preserving cents without over-allocation.
- [x] For a fully valued, base-currency-matched receipt whose location has had no subsequent stock issue, waste, count reduction or transfer-out, capitalize its allocated non-recoverable tax into the current moving-average inventory value.
- [x] Debit the mapped Inventory asset for non-recoverable invoice tax and include the amount in supplier payable; record an immutable valuation event without a duplicate inventory adjustment journal.
- [x] Keep the invoice BLOCKED if any stock movement after the linked receipt has consumed or transferred stock, because the consumed share cannot yet be reconstructed safely.
- [x] Add integration tests for fully remaining stock, stock consumed before invoice recognition, and unvalued receipts.
- [x] Extend PostgreSQL V52 and SQLite V46 event-type constraints to persist the new tax valuation audit event while preserving existing history.
- [ ] Extend cost-component tracking so invoices can be recognized after stock has been consumed, splitting the tax component between remaining Inventory and previously recognized COGS/shrinkage.
- [ ] Support non-recoverable supplier credit-note tax reversals against the same cost component, including returned goods and consumed-stock adjustments.
- [ ] Exact-head CI, review and merge pending.
- [ ] Local Windows SQLite and browser verification deferred.

This first phase is deliberately conservative: it supports capitalization only while the linked receipt stock remains untouched in its receipt location. It does not infer a consumed-stock allocation or permit a non-recoverable tax credit note.

## Accounting — immutable receipt cost-component provenance (in progress, 2027-01-01)

- [x] Add an immutable cost-component record linked to the original receipt valuation event and to its own valuation event.
- [x] Record the original receipt's base cost and each subsequently capitalized non-recoverable supplier-tax component as separate provenance rows.
- [x] Backfill historical RECEIPT_VALUATION events into the new component ledger during both PostgreSQL and SQLite migrations.
- [ ] Add immutable component-allocation rows for sale issues, waste, count reductions and transfers, preserving source receipt lineage under moving weighted-average costing.
- [ ] Allocate later supplier invoice tax between remaining Inventory and already-issued COGS/shrinkage without changing historical source movements.
- [ ] Reverse supplier credit-note tax against the same component/allocation lineage, including returned quantities.
- [ ] Add integration tests for multi-receipt blending, partial consumption, waste, transfers, later tax recognition and credit-note reversal.
- [ ] Exact-head CI, review and merge pending; local Windows SQLite verification remains deferred.

The new component rows preserve the cost provenance; they do not yet perform stock-consumption or transfer allocation. Until those allocation events exist, the existing conservative block on receipts with subsequent stock movement remains in force.
