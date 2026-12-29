package com.aicafe.finance;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExpensePaymentRepository extends JpaRepository<ExpensePayment, UUID> {
    @Query("select coalesce(sum(p.amount), 0) from ExpensePayment p where p.expense.id = :expenseId")
    BigDecimal totalPaid(@Param("expenseId") UUID expenseId);
}
