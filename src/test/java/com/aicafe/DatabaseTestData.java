package com.aicafe;
import org.springframework.jdbc.core.JdbcTemplate;
public final class DatabaseTestData {
 private DatabaseTestData(){}
 public static void clear(JdbcTemplate jdbc){
  jdbc.execute("DELETE FROM ledger_source_posting_attempts");
  jdbc.execute("DELETE FROM ledger_source_postings");
  jdbc.execute("DELETE FROM ledger_opening_balance_batches");
  jdbc.execute("DELETE FROM ledger_account_mapping_versions");
  jdbc.execute("DELETE FROM journal_lines");
  jdbc.execute("UPDATE journal_entries SET reversed_by_id=NULL WHERE reversed_by_id IS NOT NULL");
  jdbc.execute("DELETE FROM journal_entries WHERE reversal_of_id IS NOT NULL");
  jdbc.execute("DELETE FROM journal_entries");
  jdbc.execute("DELETE FROM ledger_accounts");
  jdbc.execute("DELETE FROM supplier_payment_allocations");
  jdbc.execute("DELETE FROM supplier_payments");
  jdbc.execute("DELETE FROM supplier_credit_note_lines");
  jdbc.execute("DELETE FROM supplier_credit_notes");
  jdbc.execute("DELETE FROM supplier_invoice_lines");
  jdbc.execute("DELETE FROM supplier_invoices");
  jdbc.execute("DELETE FROM purchase_order_receipt_lines");
  jdbc.execute("DELETE FROM purchase_order_receipts");
  jdbc.execute("DELETE FROM purchase_order_lines");
  jdbc.execute("DELETE FROM purchase_orders");
  jdbc.execute("DELETE FROM order_refunds");
  jdbc.execute("DELETE FROM order_adjustments");
  jdbc.execute("DELETE FROM cafe_order_items");
  jdbc.execute("DELETE FROM inventory_recipe_lines");
  jdbc.execute("DELETE FROM inventory_recipes");
  jdbc.execute("DELETE FROM inventory_currency_change_events");
  jdbc.execute("DELETE FROM inventory_receipt_cost_components");
  jdbc.execute("DELETE FROM inventory_valuation_events");
  jdbc.execute("DELETE FROM inventory_valuation_balances");
  jdbc.execute("UPDATE inventory_costing_settings SET base_currency='EUR' WHERE id=1");
  jdbc.execute("DELETE FROM inventory_stock_movements");
  jdbc.execute("DELETE FROM ingredient_purchase_prices");
  jdbc.execute("DELETE FROM ingredient_purchase_packs");
  jdbc.execute("DELETE FROM ingredients");
  jdbc.execute("DELETE FROM inventory_locations");
  jdbc.execute("DELETE FROM expense_payments");
  jdbc.execute("DELETE FROM expense_bills");
  jdbc.execute("DELETE FROM suppliers");
  jdbc.execute("DELETE FROM daily_sales_closeouts");
  jdbc.execute("DELETE FROM trusted_terminals");
  jdbc.execute("DELETE FROM cafe_orders");
  jdbc.execute("DELETE FROM menu_items");
  jdbc.execute("DELETE FROM menu_categories");
  jdbc.execute("DELETE FROM cafe_tables");
  jdbc.execute("DELETE FROM staff_users");
  jdbc.execute("DELETE FROM cafe_setup_state");
 }
}
