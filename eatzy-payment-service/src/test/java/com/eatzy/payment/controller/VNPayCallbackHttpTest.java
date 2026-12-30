package com.eatzy.payment.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.common.config.FormatRestResponse;
import com.eatzy.payment.repository.WalletRepository;
import com.eatzy.payment.service.PaymentParticipantService;
import com.eatzy.payment.service.PaymentService;
import com.eatzy.payment.service.VNPayRejection;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** VNPay reads RspCode at the top level of the answer, not inside the envelope of the API. */
class VNPayCallbackHttpTest {
    private final PaymentParticipantService participant = mock(PaymentParticipantService.class);
    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new PaymentController(mock(PaymentService.class), mock(WalletRepository.class), participant))
            .setControllerAdvice(new FormatRestResponse()).build();

    @Test
    void acceptedResultIsConfirmedSoThatVNPayStopsSendingIt() throws Exception {
        when(participant.providerCallback(any())).thenReturn(Map.of("success", true, "customerId", 7));
        mvc.perform(get("/api/v1/payment/vnpay/callback").param("vnp_TxnRef", "10_a"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"RspCode\":\"00\",\"Message\":\"Confirm Success\"}", true));
    }

    @Test
    void refusedResultNamesTheReason() throws Exception {
        when(participant.providerCallback(any()))
                .thenThrow(new VNPayRejection(VNPayRejection.WRONG_SIGNATURE, "Invalid provider signature"));
        mvc.perform(get("/api/v1/payment/vnpay/callback"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.RspCode").value("97"));
    }

    @Test
    void ourOwnFailureIsNotConfirmedSoThatVNPayTriesAgain() {
        when(participant.providerCallback(any())).thenThrow(new IllegalStateException("database away"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> mvc.perform(get("/api/v1/payment/vnpay/callback")))
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }
}
