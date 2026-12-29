package com.aicafe.tables;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CafeTableRepository extends JpaRepository<CafeTable, UUID> {
    List<CafeTable> findAllByOrderByLabelAsc();
    List<CafeTable> findAllByStatusOrderByLabelAsc(CafeTableStatus status);
    boolean existsByLabelIgnoreCase(String label);
    long countByStatus(CafeTableStatus status);
}
