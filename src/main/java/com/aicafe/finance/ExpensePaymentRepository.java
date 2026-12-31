package com.aicafe.finance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExpensePaymentRepository extends JpaRepository<ExpensePayment, UUID> {
    @Query("select coalesce(sum(p.amount), 0) from ExpensePayment p where p.expense.id = :expenseId")
    BigDecimal totalPaid(@Param("expenseId") UUID expenseId);

    @Query("select p.expense.id, sum(p.amount) from ExpensePayment p where p.expense.id in :expenseIds group by p.expense.id")
    List<Object[]> totalsByExpenseIds(@Param("expenseIds") Collection<UUID> expenseIds);

    Page<ExpensePayment> findAllByPaidAtGreaterThanEqualAndPaidAtLessThan(
        Instant start, Instant end, Pageable pageable);
}
