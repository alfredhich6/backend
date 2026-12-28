package com.aicafe.menu;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MenuCategoryRepository extends JpaRepository<MenuCategory, UUID> {
    List<MenuCategory> findAllByActiveTrueOrderBySortOrderAscNameAsc();
    List<MenuCategory> findAllByOrderBySortOrderAscNameAsc();
    boolean existsByNameIgnoreCase(String name);
}