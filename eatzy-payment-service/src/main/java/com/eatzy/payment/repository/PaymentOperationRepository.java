package com.eatzy.payment.repository;

import com.eatzy.payment.domain.PaymentOperation;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentOperationRepository extends JpaRepository<PaymentOperation, String> { }
