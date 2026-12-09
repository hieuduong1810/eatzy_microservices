package com.eatzy.restaurant.ops.repository;

import com.eatzy.restaurant.ops.domain.OpeningHours;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface OpeningHoursRepository extends JpaRepository<OpeningHours, Long> {
    List<OpeningHours> findByRestaurantIdOrderByDayOfWeekAscSeqAsc(Long restaurantId);
    void deleteByRestaurantId(Long restaurantId);
}
