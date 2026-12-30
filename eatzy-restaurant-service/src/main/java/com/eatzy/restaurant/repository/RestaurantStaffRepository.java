package com.eatzy.restaurant.repository;

import com.eatzy.restaurant.domain.RestaurantStaff;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RestaurantStaffRepository extends JpaRepository<RestaurantStaff, Long> {
    Optional<RestaurantStaff> findByUserIdAndActiveTrue(Long userId);

    Optional<RestaurantStaff> findByIdAndRestaurantId(Long id, Long restaurantId);

    List<RestaurantStaff> findByRestaurantIdOrderById(Long restaurantId);

    List<RestaurantStaff> findByRestaurantIdAndActiveTrue(Long restaurantId);

    boolean existsByUserId(Long userId);

    long countByRestaurantId(Long restaurantId);
}
