package com.aicafe.orders;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface CafeOrderRepository extends JpaRepository<CafeOrder,UUID>{
 Optional<CafeOrder> findByPublicId(UUID publicId);
}