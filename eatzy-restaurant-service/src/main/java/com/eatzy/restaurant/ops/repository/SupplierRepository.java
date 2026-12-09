package com.eatzy.restaurant.ops.repository;

import com.eatzy.restaurant.ops.domain.Supplier;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SupplierRepository extends JpaRepository<Supplier, Long> {
    List<Supplier> findByRestaurantId(Long restaurantId);
}
