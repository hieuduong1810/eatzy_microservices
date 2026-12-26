package com.eatzy.restaurant.ops.repository;

import com.eatzy.restaurant.ops.domain.StaffShift;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StaffShiftRepository extends JpaRepository<StaffShift, Long> {
    List<StaffShift> findByRestaurantId(Long restaurantId);
    void deleteByRestaurantId(Long restaurantId);
}
