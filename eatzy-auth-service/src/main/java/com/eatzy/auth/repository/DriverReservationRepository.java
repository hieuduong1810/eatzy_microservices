package com.eatzy.auth.repository;
import com.eatzy.auth.domain.DriverReservation;
import org.springframework.data.jpa.repository.JpaRepository;
public interface DriverReservationRepository extends JpaRepository<DriverReservation, String> { }
