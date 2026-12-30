package com.aicafe.menu;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MenuItemRepository extends JpaRepository<MenuItem, UUID> {
    List<MenuItem> findAllByAvailableTrueAndCategoryActiveTrueOrderByCategorySortOrderAscNameAsc();
    List<MenuItem> findAllByOrderByCategorySortOrderAscNameAsc();

    @Modifying
    @Query(value = "UPDATE menu_items SET name = name WHERE id = :id", nativeQuery = true)
    int lockForRecipeVersion(@Param("id") UUID id);
}