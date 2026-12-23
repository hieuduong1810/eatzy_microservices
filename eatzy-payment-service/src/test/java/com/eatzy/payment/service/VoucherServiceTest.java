package com.eatzy.payment.service;

import com.eatzy.common.util.SecurityUtils;
import com.eatzy.payment.designpattern.adapter.AuthServiceClient;
import com.eatzy.payment.designpattern.adapter.OrderServiceClient;
import com.eatzy.payment.domain.Voucher;
import com.eatzy.payment.repository.VoucherRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class VoucherServiceTest {
    @Test
    void availableVouchersFetchUsageOnceAndKeepRemainingUsageInResponse() throws Exception {
        VoucherRepository repository = mock(VoucherRepository.class);
        OrderServiceClient orders = mock(OrderServiceClient.class);
        var reservations=mock(com.eatzy.payment.repository.VoucherReservationRepository.class);
        VoucherService service = new VoucherService(repository, orders, mock(AuthServiceClient.class),reservations);
        Voucher available = voucher(1L, 3);
        Voucher exhausted = voucher(2L, 1);
        when(repository.findAvailableVouchersForOrder(eq(7L), any())).thenReturn(List.of(available, exhausted));
        when(reservations.countByVoucherIdAndCustomerIdAndActiveTrue(1L, 9L)).thenReturn(1L);
        when(reservations.countByVoucherIdAndCustomerIdAndActiveTrue(2L, 9L)).thenReturn(1L);

        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserId).thenReturn(9L);
            var result = service.getVouchersByRestaurantId(7L);

            assertThat(result).hasSize(1);
            assertThat(result.get(0).getRemainingUsage()).isEqualTo(2);
        }
        verify(reservations, times(1)).countByVoucherIdAndCustomerIdAndActiveTrue(1L, 9L);
        verify(reservations, times(1)).countByVoucherIdAndCustomerIdAndActiveTrue(2L, 9L);
        verifyNoMoreInteractions(orders);
    }

    private Voucher voucher(Long id, int limit) {
        Voucher voucher = new Voucher();
        voucher.setId(id);
        voucher.setActive(true);
        voucher.setUsageLimitPerUser(limit);
        return voucher;
    }
}
