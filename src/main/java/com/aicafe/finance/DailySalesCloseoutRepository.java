package com.aicafe.finance;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DailySalesCloseoutRepository extends JpaRepository<DailySalesCloseout, UUID> {
    Optional<DailySalesCloseout> findByBusinessDateAndTimeZone(LocalDate businessDate, String timeZone);
    List<DailySalesCloseout> findTop30ByOrderByOpenedAtDesc();
}
