package com.aicafe.finance;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExpenseBookkeepingService {
    private final SupplierRepository suppliers;
    private final ExpenseBillRepository bills;
    private final ExpensePaymentRepository payments;
    private final AccountingExpensePostingService accountingPosting;
    public ExpenseBookkeepingService(SupplierRepository suppliers, ExpenseBillRepository bills,
            ExpensePaymentRepository payments, AccountingExpensePostingService accountingPosting) {
        this.suppliers = suppliers; this.bills = bills; this.payments = payments;
        this.accountingPosting = accountingPosting;
    }

    @Transactional(readOnly=true)
    public List<SupplierView> suppliers() { return suppliers.findAllByOrderByNameAsc().stream().map(SupplierView::from).toList(); }

    @Transactional
    public SupplierView createSupplier(ExpenseBookkeepingController.SupplierRequest r) {
        if (suppliers.existsByNameIgnoreCase(r.name().trim()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A supplier with this name already exists");
        return SupplierView.from(suppliers.saveAndFlush(new Supplier(r.name(), r.contactName(), r.email(),
            r.phone(), r.address(), r.taxIdentifier(), r.notes())));
    }

    @Transactional(readOnly=true)
    public List<ExpenseView> expenses() {
        return bills.findTop500ByOrderByIncurredDateDescCreatedAtDesc().stream().map(this::view).toList();
    }

    @Transactional
    public ExpenseView createExpense(ExpenseBookkeepingController.ExpenseRequest r, String actor) {
        if (r.dueDate() != null && r.dueDate().isBefore(r.incurredDate()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Due date cannot be before the expense date");
        if (r.netAmount().add(r.taxAmount()).compareTo(r.grossAmount()) != 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gross amount must equal net amount plus tax");
        String taxTreatment = r.taxTreatment();
        if (r.taxAmount().signum() == 0) {
            if (taxTreatment != null && !"NONE".equals(taxTreatment))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A zero-tax expense must use tax treatment NONE");
            taxTreatment = "NONE";
        } else if (taxTreatment == null) {
            taxTreatment = "UNSPECIFIED";
        } else if ("NONE".equals(taxTreatment)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A tax-bearing expense must specify RECOVERABLE or NON_RECOVERABLE treatment");
        }
        Supplier supplier = null;
        if (r.supplierId() != null) {
            supplier = suppliers.findById(r.supplierId())
                .filter(Supplier::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Supplier does not exist or is inactive"));
        }
        ExpenseBill bill = new ExpenseBill(supplier, r.invoiceNumber(), r.description(), r.category(),
            r.incurredDate(), r.dueDate(), r.currency(), r.netAmount(), r.taxAmount(), r.grossAmount(), taxTreatment, r.recurring(), actor);
        ExpenseBill saved = bills.saveAndFlush(bill);
        accountingPosting.postBill(saved, actor);
        return view(saved);
    }

    @Transactional
    public ExpenseView addPayment(UUID id, ExpenseBookkeepingController.ExpensePaymentRequest r, String actor) {
        ExpenseBill bill = bills.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expense bill not found"));
        BigDecimal totalPaid = payments.totalPaid(id);
        try {
            ExpensePayment payment = new ExpensePayment(bill, r.amount(), r.method(), r.reference(), r.note(), actor);
            bill.addPayment(payment, totalPaid);
            ExpensePayment savedPayment = payments.saveAndFlush(payment);
            ExpenseBill savedBill = bills.saveAndFlush(bill);
            accountingPosting.postPayment(savedPayment, actor);
            return view(savedBill);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }

    private ExpenseView view(ExpenseBill b) {
        BigDecimal paid = payments.totalPaid(b.getId());
        return new ExpenseView(b.getId(), b.getSupplier()==null?null:b.getSupplier().getId(),
            b.getSupplier()==null?null:b.getSupplier().getName(), b.getInvoiceNumber(), b.getDescription(),
            b.getCategory(), b.getIncurredDate(), b.getDueDate(), b.getCurrency(), b.getNetAmount(),
            b.getTaxAmount(), b.getTaxTreatment(), b.getGrossAmount(), paid, b.getGrossAmount().subtract(paid), b.getStatus(),
            b.isRecurring(), b.getCreatedAt(), b.getCreatedBy(),
            b.getPayments().stream().map(ExpensePaymentView::from).toList());
    }

    public record SupplierView(UUID id, String name, String contactName, String email, String phone,
        String address, String taxIdentifier, String notes, boolean active) {
        static SupplierView from(Supplier s) { return new SupplierView(s.getId(),s.getName(),s.getContactName(),
            s.getEmail(),s.getPhone(),s.getAddress(),s.getTaxIdentifier(),s.getNotes(),s.isActive()); }
    }
    public record ExpensePaymentView(UUID id, BigDecimal amount, java.time.Instant paidAt, String method,
        String reference, String note, String recordedBy) {
        static ExpensePaymentView from(ExpensePayment p) { return new ExpensePaymentView(p.getId(),p.getAmount(),
            p.getPaidAt(),p.getMethod(),p.getReference(),p.getNote(),p.getRecordedBy()); }
    }
    public record ExpenseView(UUID id, UUID supplierId, String supplierName, String invoiceNumber,
        String description, String category, java.time.LocalDate incurredDate, java.time.LocalDate dueDate,
        String currency, BigDecimal netAmount, BigDecimal taxAmount, String taxTreatment, BigDecimal grossAmount,
        BigDecimal paidAmount, BigDecimal outstandingAmount, String status, boolean recurring,
        java.time.Instant createdAt, String createdBy, List<ExpensePaymentView> payments) {}
}
