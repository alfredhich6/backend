package com.aicafe.staff;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StaffUserRepository extends JpaRepository<StaffUser, UUID> {
    boolean existsByRole(StaffRole role);
    Optional<StaffUser> findByUsernameIgnoreCase(String username);
}
