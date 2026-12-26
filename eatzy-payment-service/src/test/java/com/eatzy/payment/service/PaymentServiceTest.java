package com.eatzy.payment.service;

import com.eatzy.payment.designpattern.adapter.AuthServiceClient;
import com.eatzy.payment.designpattern.adapter.OrderServiceClient;
import com.eatzy.payment.designpattern.adapter.SystemConfigServiceClient;
import com.eatzy.payment.designpattern.strategy.PaymentStrategyFactory;
import com.eatzy.payment.domain.Voucher;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PaymentServiceTest {
    @Test
    void repeatingVoucherIdCannotMultiplyItsDiscount() {
        VoucherService vouchers = mock(VoucherService.class);
        PaymentService payments = new PaymentService(mock(WalletService.class), mock(WalletTransactionService.class),
                vouchers, mock(AuthServiceClient.class), mock(OrderServiceClient.class),
                mock(PaymentStrategyFactory.class), mock(SystemConfigServiceClient.class));
        Voucher voucher = new Voucher();
        voucher.setId(1L);
        voucher.setActive(true);
        voucher.setDiscountType("FIXED");
        voucher.setDiscountValue(new BigDecimal("20.00"));
        when(vouchers.findVoucherEntityById(1L)).thenReturn(voucher);

        BigDecimal discount = payments.calculateVoucherDiscount(List.of(1L, 1L), new BigDecimal("100.00"),
                2L, 3L, BigDecimal.ZERO);

        assertThat(discount).isEqualByComparingTo("20.00");
        verify(vouchers, times(1)).findVoucherEntityById(1L);
    }

    private PaymentService withConfig(SystemConfigServiceClient config) {
        return new PaymentService(mock(WalletService.class), mock(WalletTransactionService.class),
                mock(VoucherService.class), mock(AuthServiceClient.class), mock(OrderServiceClient.class),
                mock(PaymentStrategyFactory.class), config);
    }

    @Test
    void commissionComesFromSystemConfiguration() {
        var config = mock(SystemConfigServiceClient.class);
        when(config.getSystemConfigurationByKey("RESTAURANT_COMMISSION_RATE")).thenReturn(java.util.Map.of("configValue", "15"));
        when(config.getSystemConfigurationByKey("DRIVER_COMMISSION_RATE")).thenReturn(java.util.Map.of("configValue", "20"));
        var result = withConfig(config).calculateCommissions(new BigDecimal("20000"), new BigDecimal("100000"));
        assertThat(result.get("restaurantEarnings")).isEqualByComparingTo("85000");
        assertThat(result.get("driverEarnings")).isEqualByComparingTo("16000");
    }

    @Test
    void missingOrOutOfRangeCommissionIsAnErrorNotAHiddenDefault() {
        var config = mock(SystemConfigServiceClient.class);
        var payments = withConfig(config);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> payments.calculateCommissions(new BigDecimal("20000"), new BigDecimal("100000")))
                .hasMessageContaining("Commission configuration is unavailable");
        when(config.getSystemConfigurationByKey(anyString())).thenReturn(java.util.Map.of("configValue", "150"));
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> payments.calculateCommissions(new BigDecimal("20000"), new BigDecimal("100000")))
                .hasMessageContaining("Commission configuration is unavailable");
    }
}
