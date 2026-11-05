package com.eatzy.payment.controller;

import com.eatzy.payment.dto.request.PaymentOperationRequest;
import com.eatzy.payment.service.PaymentParticipantService;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/internal/payment")
@PreAuthorize("hasAuthority('ROLE_INTERNAL_ORDER')")
public class InternalPaymentController {
    private final PaymentParticipantService participant;
    public InternalPaymentController(PaymentParticipantService participant) { this.participant = participant; }

    @PostMapping("/operations/{operationKey}")
    public Map<String, Object> operate(@PathVariable String operationKey, @RequestBody PaymentOperationRequest request) {
        return participant.execute(operationKey, request);
    }

    @GetMapping("/orders/{orderId}")
    public Map<String, Object> status(@PathVariable Long orderId) { return participant.status(orderId); }
}
