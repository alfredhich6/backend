# Accounting and Financial Statements — General Ledger Foundation

Status: Stage A ledger foundation, Stage B opening balances/account mappings, and Stage C1 sales/tender/refund posting backend are merged (2026-12-31).

## Purpose

Introduce a controlled, auditable general ledger without presenting formal financial statements from incomplete or ambiguously classified operational data. The existing Finance reports remain operational reports until the ledger, source mappings, opening balances, and period controls are verified.

## Current source-system boundaries

The current application has several useful but distinct records:

- Completed orders snapshot sales currency, discounts, tax assessment, tips, tender and refund allocations.
- Inventory valuation events record stock value movements in the configured base currency.
- Order-level inventory costing records COGS coverage and currency. The current profitability report can include estimated shortage cost; that estimate is not necessarily a physical inventory asset movement.
- Supplier invoices, credits and payments are recorded in Purchasing with their source currency.
- Expense bills and their append-only payments are recorded separately, also in their source currency.
- Daily cash closeouts are till-reconciliation snapshots, not a second source of sales revenue.

These records must not be collapsed into a single total or posted twice.

## Ledger invariants

1. Every posted journal entry has at least two lines and balances exactly: total debits equal total credits in the journal currency.
2. A journal entry uses one ISO currency only. Cross-currency journals require an explicit, evidenced FX transaction and balancing treatment; the system never infers an exchange rate.
3. Posted entries and their lines are immutable. Corrections use a separately posted reversal linked to the original entry, followed by a corrected entry when appropriate.
4. Drafts are not included in ledger balances or statements.
5. Every posted journal records its effective date, posting timestamp, actor, description, source type/reference, and an idempotency key/fingerprint where generated from an operational source.
6. Source posting is idempotent. Retrying the same source event cannot create a second journal; reusing a request key with different content is rejected.
7. Account codes are unique. Accounts have an explicit account type and normal balance. Deactivated accounts remain in history and cannot receive new postings.
8. No journal may post to a deactivated account or to an account whose currency restrictions are incompatible with the journal.
9. Period closing is a separate control. A closed period cannot accept new or backdated postings without an explicit, audited reopening/adjustment workflow.
10. All amounts use decimal arithmetic and the currency's supported precision. No floating-point money calculations.

## Initial chart of accounts

The first implementation should provide a Manager-controlled chart of accounts with account code, name, account type (ASSET, LIABILITY, EQUITY, REVENUE, EXPENSE), normal balance, active state, system-account designation, and audit metadata.

A sensible starter chart may be offered as an editable template, but the application must not silently decide the café's tax treatment, expense classification, inventory accounting policy, retained earnings, or opening balances. No account is considered mapped to an operational source merely because its name looks similar.

## Journal workflow

The first ledger API increment should support:

- Listing accounts and journal entries with bounded date filters and pagination.
- Creating a draft journal with a reason/description, effective date, one currency, and at least two debit/credit lines.
- Server-side validation of positive line amounts, exactly one side per line, account eligibility, currency consistency, and balanced totals.
- Posting a draft atomically, recording the authenticated Manager and immutable posting timestamp.
- Reversing a posted journal by creating a new balanced journal with the debit/credit sides swapped and a required reason. Never mutate the original.
- Idempotent posting/reversal requests and conflict responses for changed-payload retries.
- No arbitrary deletion of posted records.

Manual journals are an accounting control surface, not a substitute for source integration. A journal should identify whether it is an opening balance, correction, or other documented manual adjustment.

## Source integration sequence

Do not enable automatic posting until each source has a documented mapping and integration tests proving exactly-once posting:

1. Opening balances: explicit Manager-entered effective date, source/evidence, account-by-account balances, and a balanced opening journal. No balances are inferred from incomplete history.
2. Sales and tenders: recognize revenue, tax liability, tips payable, cash/card/other clearing, unpaid receivables, discounts, and refunds from immutable order snapshots. Refunds must use their recorded allocation between sales, tax and tips. Unassessed tax orders cannot be silently posted as tax-free.
3. Inventory and COGS: post only actual valued stock movements and actual COGS. Estimated shortage COGS must be kept separate and must not credit inventory for stock that was never present or issued. First add a distinct actual-versus-estimated COGS representation if needed.
4. Purchasing: post received inventory only when receipt quantity and actual cost evidence are available; post supplier invoice/AP and credits only through controlled matching. Payments debit AP and credit the appropriate cash/bank clearing account. Preserve source currency and explicit FX evidence.
5. Expenses: post expense bills and payments with a configured account mapping. Do not assume input tax is recoverable; tax classification/recoverability must be explicitly configured or left unposted pending review.
6. Cash closeouts: reconcile cash and external card batch clearing balances. Do not post gross sales again from a closeout snapshot.

Each source posting needs a unique source identity, source event timestamp, accounting effective date, currency, mapping version, and audit trail. Late corrections must use adjustment/reversal entries.


## Stage B — opening balances and account mappings

### Opening balances
- A Manager records one opening-balance batch per currency. The batch requires an effective date and an evidence description; account balances are entered explicitly and are never inferred from sales, Purchasing, Inventory, or expense history.
- Each account appears at most once in a batch. Amounts must be positive, have at most two decimal places, use one currency, and identify either a debit or a credit balance.
- If entered balances do not net to zero, the Manager must explicitly select an active Equity account as the balancing offset. The API creates and immediately posts one balanced `OPENING_BALANCE` journal and stores a batch record linked to that journal.
- The batch and journal share an idempotency request ID and payload fingerprint. Identical retries return the existing batch; changed-payload reuse conflicts. A unique currency constraint prevents a second opening batch for that currency.
- Opening batches are immutable. Corrections use the normal reversal and adjustment journal workflow; they do not overwrite the original opening entry.

### Effective-dated source mappings
- Mapping versions are append-only and keyed by an explicit source role. Every version records the target account, effective-from date, reason, Manager actor, timestamp, request ID and payload fingerprint.
- Mapping changes cannot be backdated. A new version must have a later effective date than the previous version; historical versions remain available for source-date resolution.
- The API exposes mapping definitions, full version history and the effective mapping set for a supplied accounting date.
- Known source roles enforce account type: revenue and contra-revenue discounts/refunds to REVENUE, tax/tips/payables to LIABILITY, tender/receivable/inventory assets to ASSET, COGS/operating costs to EXPENSE, and opening-balance equity to EQUITY. Custom `EXPENSE_<CATEGORY>` keys are allowed for future category-specific expense mapping.
- A currently effective mapping prevents its target account from being deactivated. The Manager must first schedule a replacement mapping.
- Mapping configuration does not itself post operational transactions. Automatic source posting remains Stage C and must resolve the mapping effective on the source event's accounting date.


## Stage C1 — sales, tenders and refunds

- Completed orders create one source event keyed by the immutable public order ID. Paid sales debit the mapped cash/card/other clearing account; unpaid completions debit accounts receivable.
- Sales revenue is posted separately from tax and tips. Inclusive-tax orders split the saved gross subtotal into revenue and assessed tax using the immutable order tax snapshot; discounts are posted to a contra-revenue account. Explicit 0% tax is assessed and may post; an unconfigured tax snapshot is not silently treated as tax-free.
- Tips are credited to a tips-payable liability. Tax is credited to tax payable only when the saved assessed tax amount is positive.
- Each refund creates a separate journal event: sales refund debits contra-revenue, tax and tip components debit their respective liabilities, and the selected refund tender account is credited. A refund cannot post until its original sale journal is posted.
- Source events have one unique source identity, immutable payload fingerprint, current outcome (POSTED/BLOCKED/EXCLUDED), and append-only attempt history. Journal request IDs derive from source posting IDs, preventing duplicate journals.
- Missing mappings, inactive/currency-restricted accounts, and unassessed tax produce a BLOCKED source event while allowing the operational order/refund workflow to complete. Managers can inspect the reason and retry after correcting configuration. A retry resolves mappings effective on the source event's accounting date; mapping history is not rewritten.
- This stage posts only sales/tender/refund entries. Inventory asset and ingredient COGS postings, Purchasing, supplier payments, expenses, closeouts and statements remain separate later integrations. Estimated inventory shortage COGS is not credited to Inventory.

Stage B intentionally does not infer statutory tax recoverability, supplier FX, historical account assignments, or opening balances. No source event is posted merely because a mapping exists.

## Financial statement release gates

Do not expose a formal Trial Balance, Profit and Loss, or Balance Sheet as authoritative until all relevant gates pass:

- Opening balances are complete and balanced.
- Required operational source mappings are configured and validated.
- Every in-scope source transaction is either posted, explicitly excluded with a reason, or listed as an unresolved exception.
- No duplicate source postings exist.
- Debits and credits balance for every currency and reporting period.
- Tax, refunds, tips, supplier credits, inventory/COGS, and expense treatment are accounted for consistently.
- Period controls prevent unapproved backdating.
- Reconciliation reports identify unposted events and account/source mismatches.

A trial balance may be provided as a diagnostic only when its scope and unposted exceptions are explicit. It must not be labelled a complete statutory statement while gaps remain.

## Implementation stages

- Stage A: chart of accounts, immutable journal entry/line model, draft/post/reversal lifecycle, idempotency, Manager authorization, and SQLite migrations/tests.
- Stage B: opening balances and source-to-account mapping configuration with audit history.
- Stage C: source posting adapters, one workflow at a time, with exactly-once integration tests.
- Stage D: period controls, reconciliation/exception reporting, and multi-currency-safe trial balance.
- Stage E: Profit and Loss and Balance Sheet only after the release gates above are met.

## Explicit non-goals for Stage A

- No automatic posting of historical orders, expenses, supplier invoices, payments, inventory movements, or closeouts.
- No inferred opening balances, account mappings, FX rates, tax deductibility, or statutory accounting rules.
- No claim of net profit from the existing ingredient contribution metric.
- No deletion or rewriting of operational source records.


## Stage C2b — Inventory valuation event integration

PostgreSQL V45 and SQLite V39 expand the source-posting type constraints to include `INVENTORY_ADJUSTMENT` and the supported valuation event types. The SQLite migration rebuilds the source-posting and attempt-history tables while copying every existing row and restoring indexes/constraints. The existing inventory valuation adjustment adapter is invoked immediately after each immutable valuation event is saved. It handles valued receipts, waste, stock-count reductions and evidence-backed count gains. A missing/inactive/currency-incompatible account mapping creates a BLOCKED source posting and attempt; it does not prevent the operational stock movement. A Manager can correct the mapping and retry the source event. Replaying the same request cannot create a second journal.

The adapter deliberately excludes location transfers because they do not change total inventory value, and excludes opening valuation because that is captured by the explicit opening-balance batch. Actual sale issues continue through the separate Stage C2a COGS adapter; estimated shortage costs never credit Inventory Asset.



## Supplier credit-note posting policy

Supplier credit notes are posted as append-only source journals only after the related supplier invoice liability journal is already POSTED. For tax-free credits, the journal debits `SUPPLIER_PAYABLE` and credits an explicitly configured `SUPPLIER_CREDIT_NOTE_ADJUSTMENT` account effective on the credit date and in the credit currency. Managers must map this account to the appropriate contra-purchase/adjustment account for their accounting policy. Non-zero tax credit remains BLOCKED until recoverable/non-recoverable tax treatment and mappings are implemented.

A credit-note quantity is commercial evidence only; it does not prove that goods were physically returned. Credit-note posting never changes stock automatically. Physical returns must be recorded through a separate inventory return movement with independent quantity, valuation and accounting evidence. Supplier credit-note posting and physical inventory return accounting must not both reverse the same inventory value.
