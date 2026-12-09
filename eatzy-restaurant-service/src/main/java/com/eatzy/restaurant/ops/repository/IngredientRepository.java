package com.eatzy.restaurant.ops.repository;

import com.eatzy.restaurant.ops.domain.Ingredient;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface IngredientRepository extends JpaRepository<Ingredient, Long> {
    List<Ingredient> findByRestaurantId(Long restaurantId);
}
