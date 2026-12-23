package com.eatzy.restaurant.repository;

import com.eatzy.restaurant.domain.StockReservation;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.*;

import java.util.Optional;

public interface StockReservationRepository extends JpaRepository<StockReservation, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from StockReservation r where r.orderId=:id")
    Optional<StockReservation> findLocked(Long id);
}
