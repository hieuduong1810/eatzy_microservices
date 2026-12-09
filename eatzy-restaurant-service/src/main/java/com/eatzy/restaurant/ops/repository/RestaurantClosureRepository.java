package com.eatzy.restaurant.ops.repository;

import com.eatzy.restaurant.ops.domain.RestaurantClosure;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface RestaurantClosureRepository extends JpaRepository<RestaurantClosure, Long> {
    List<RestaurantClosure> findByRestaurantId(Long restaurantId);
}
