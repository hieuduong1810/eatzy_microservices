package com.eatzy.restaurant.ops.repository;

import com.eatzy.restaurant.ops.domain.IngredientStock;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface IngredientStockRepository extends JpaRepository<IngredientStock, Long> {
    List<IngredientStock> findByRestaurantId(Long restaurantId);
}
