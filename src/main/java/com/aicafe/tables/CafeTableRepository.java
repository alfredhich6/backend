package com.aicafe.tables;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CafeTableRepository extends JpaRepository<CafeTable, UUID> {
    List<CafeTable> findAllByOrderByLabelAsc();
    List<CafeTable> findAllByStatusOrderByLabelAsc(CafeTableStatus status);
    boolean existsByLabelIgnoreCase(String label);
    long countByStatus(CafeTableStatus status);

    @Query("select coalesce(sum(t.seats), 0) from CafeTable t where t.status = :status")
    long seatsByStatus(@Param("status") CafeTableStatus status);
}
