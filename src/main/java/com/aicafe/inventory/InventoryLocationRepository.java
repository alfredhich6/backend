package com.aicafe.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InventoryLocationRepository extends JpaRepository<InventoryLocation, UUID> {
    List<InventoryLocation> findAllByOrderByNameAsc();
    boolean existsByNameIgnoreCase(String name);
}
