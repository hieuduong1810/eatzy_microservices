package com.eatzy.payment.repository;

import com.eatzy.payment.domain.VoucherReservation;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VoucherReservationRepository extends JpaRepository<VoucherReservation, Long> {
    long countByVoucherIdAndCustomerIdAndActiveTrue(Long voucherId, Long customerId);
    List<VoucherReservation> findByOrderIdAndActiveTrueOrderByVoucherId(Long orderId);
}
