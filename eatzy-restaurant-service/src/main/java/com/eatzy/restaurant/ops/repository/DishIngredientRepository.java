package com.eatzy.restaurant.ops.repository;

import com.eatzy.restaurant.ops.domain.DishIngredient;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface DishIngredientRepository extends JpaRepository<DishIngredient, Long> {
    List<DishIngredient> findByDishId(Long dishId);
    List<DishIngredient> findByDishIdIn(java.util.Collection<Long> dishIds);
    void deleteByDishId(Long dishId);
}
