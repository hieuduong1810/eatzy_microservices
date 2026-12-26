package com.eatzy.restaurant.ops.repository;

import com.eatzy.restaurant.ops.domain.StockTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StockTransactionRepository extends JpaRepository<StockTransaction, Long> {
    List<StockTransaction> findByRestaurantIdAndTsBetweenOrderByTsAsc(Long restaurantId, java.time.Instant from, java.time.Instant to);
    boolean existsBySourceOrderIdAndType(Long sourceOrderId, StockTransaction.Type type);
}
