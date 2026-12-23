package com.eatzy.payment.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.payment.domain.Voucher;
import com.eatzy.payment.repository.*;
import com.eatzy.payment.designpattern.adapter.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

@SpringJUnitConfig({PaymentParticipantIntegrationTest.Config.class, VoucherAdministrationIntegrationTest.Config.class})
class VoucherAdministrationIntegrationTest {
    @Configuration static class Config {
        @Bean VoucherService vouchers(VoucherRepository repository, VoucherReservationRepository reservations) {
            return new VoucherService(repository, mock(OrderServiceClient.class), mock(AuthServiceClient.class), reservations);
        }
    }
    @Autowired VoucherRepository repository;
    @Autowired VoucherReservationRepository reservations;
    @Autowired VoucherService service;
    @BeforeEach void reset() { reservations.deleteAll(); repository.deleteAll(); }
    Voucher valid() {
        return Voucher.builder().code("SYNTHETIC").discountType("FIXED").discountValue(new BigDecimal("5.00"))
                .totalQuantity(5).remainingQuantity(3).active(false).restaurantIds(List.of(2L)).build();
    }
    Voucher patch(long id) { var v = new Voucher(); v.setId(id); v.setActive(null); return v; }
    @Test void renameAndPartialUpdatePreserveUsageStockAndInactiveState() throws Exception {
        var saved = repository.saveAndFlush(valid());
        var patch = patch(saved.getId()); patch.setCode("RENAMED"); patch.setDescription("Changed");
        service.updateVoucher(patch);
        var current = repository.findById(saved.getId()).orElseThrow();
        assertThat(current.getCode()).isEqualTo("RENAMED");
        assertThat(current.getDescription()).isEqualTo("Changed");
        assertThat(current.getActive()).isFalse();
        assertThat(current.getRemainingQuantity()).isEqualTo(3);
    }
    @Test void initialRemainingAndVersionCannotBeInjected() throws Exception {
        var v = valid(); v.setRemainingQuantity(999); v.setVersion(500L);
        var created = service.createVoucher(v);
        var current = repository.findById(created.getId()).orElseThrow();
        assertThat(current.getRemainingQuantity()).isEqualTo(5);
        assertThat(current.getVersion()).isLessThan(500L);
    }
    @Test void unlimitedVoucherIgnoresInjectedRemainingStock() throws Exception {
        var v = valid(); v.setTotalQuantity(null); v.setRemainingQuantity(1);
        var created = service.createVoucher(v);
        assertThat(repository.findById(created.getId()).orElseThrow().getRemainingQuantity()).isNull();
    }
    @Test void quantityIsSignedAdjustmentAndCannotRemoveAlreadyUsedStock() throws Exception {
        var saved = repository.saveAndFlush(valid());
        var patch = patch(saved.getId()); patch.setTotalQuantity(2); service.updateVoucher(patch);
        var current = repository.findById(saved.getId()).orElseThrow();
        assertThat(current.getTotalQuantity()).isEqualTo(7); assertThat(current.getRemainingQuantity()).isEqualTo(5);
        patch.setTotalQuantity(-4); service.updateVoucher(patch);
        current = repository.findById(saved.getId()).orElseThrow();
        assertThat(current.getTotalQuantity()).isEqualTo(3); assertThat(current.getRemainingQuantity()).isOne();
        patch.setTotalQuantity(-2);
        assertThatThrownBy(() -> service.updateVoucher(patch)).isInstanceOf(IdInvalidException.class);
        assertThat(repository.findById(saved.getId()).orElseThrow().getRemainingQuantity()).isOne();
    }
    @Test void quantityOverflowRollsBackOtherFields() {
        var v = valid(); v.setTotalQuantity(Integer.MAX_VALUE); v.setRemainingQuantity(Integer.MAX_VALUE);
        var saved = repository.saveAndFlush(v);
        var patch = patch(saved.getId()); patch.setTotalQuantity(1); patch.setDescription("Must roll back");
        assertThatThrownBy(() -> service.updateVoucher(patch)).isInstanceOf(IdInvalidException.class);
        var current = repository.findById(saved.getId()).orElseThrow();
        assertThat(current.getTotalQuantity()).isEqualTo(Integer.MAX_VALUE); assertThat(current.getDescription()).isNull();
    }
    @Test void unlimitedStockCannotBeSilentlyConvertedToLimitedStock() {
        var v = valid(); v.setTotalQuantity(null); v.setRemainingQuantity(null);
        var saved = repository.saveAndFlush(v);
        var patch = patch(saved.getId()); patch.setTotalQuantity(1);
        assertThatThrownBy(() -> service.updateVoucher(patch)).isInstanceOf(IdInvalidException.class);
        assertThat(repository.findById(saved.getId()).orElseThrow().getTotalQuantity()).isNull();
    }
    @Test void invalidDatesAndMoneyRollbackEntirePatch() {
        var saved = repository.saveAndFlush(valid());
        for (String invalid : List.of("-1", "0.001", "100000000")) {
            var patch = patch(saved.getId()); patch.setDiscountValue(new BigDecimal(invalid)); patch.setActive(true);
            assertThatThrownBy(() -> service.updateVoucher(patch)).isInstanceOf(IdInvalidException.class);
            assertThat(repository.findById(saved.getId()).orElseThrow().getActive()).isFalse();
        }
        var patch = patch(saved.getId()); patch.setStartDate(Instant.parse("2030-02-01T00:00:00Z"));
        patch.setEndDate(Instant.parse("2030-01-01T00:00:00Z"));
        assertThatThrownBy(() -> service.updateVoucher(patch)).isInstanceOf(IdInvalidException.class);
        assertThat(repository.findById(saved.getId()).orElseThrow().getStartDate()).isNull();
    }
    @Test void missingDiscountTypeIsValidationFailureNotNullPointer() {
        var v = valid(); v.setDiscountType(null);
        assertThatThrownBy(() -> service.createVoucher(v)).isInstanceOf(IdInvalidException.class);
        assertThat(repository.count()).isZero();
    }
    @Test void duplicateRenameAndRepeatedRestaurantIdsAreRejectedWithoutWrites() {
        var first = repository.saveAndFlush(valid());
        var second = valid(); second.setCode("SECOND"); second = repository.saveAndFlush(second);
        var patch = patch(second.getId()); patch.setCode(first.getCode());
        assertThatThrownBy(() -> service.updateVoucher(patch)).isInstanceOf(IdInvalidException.class);
        patch.setCode(null); patch.setRestaurantIds(List.of(2L, 2L));
        assertThatThrownBy(() -> service.updateVoucher(patch)).isInstanceOf(IdInvalidException.class);
    }
    @Test void deleteDisablesRatherThanRemovingAuditIdentity() {
        var saved = repository.saveAndFlush(valid()); service.deleteVoucher(saved.getId()); service.deleteVoucher(saved.getId());
        assertThat(repository.findById(saved.getId()).orElseThrow().getActive()).isFalse();
    }
}
