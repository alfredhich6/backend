package com.aicafe.finance;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExpenseBillRepository extends JpaRepository<ExpenseBill, UUID> {
    List<ExpenseBill> findTop500ByOrderByIncurredDateDescCreatedAtDesc();
    Page<ExpenseBill> findAllByIncurredDateGreaterThanEqualAndIncurredDateLessThan(
        LocalDate start, LocalDate end, Pageable pageable);
}
