package com.eatzy.order.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

class ReqOrderDTOTest {
    @Test
    void validatesNestedIdsAndQuantityBeforeCallingDownstreamServices() {
        ReqOrderDTO req = validRequest();
        req.setCustomer(new ReqOrderDTO.Customer(null));
        req.setOrderItems(
                List.of(
                        new ReqOrderDTO.OrderItem(
                                null, new ReqOrderDTO.OrderItem.Dish(null), 0, null)));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var paths =
                    factory.getValidator().validate(req).stream()
                            .map(v -> v.getPropertyPath().toString())
                            .collect(Collectors.toSet());
            assertThat(paths)
                    .contains("customer.id", "orderItems[0].dish.id", "orderItems[0].quantity");
        }
    }

    @Test
    void rejectsEmptyOrderAndAcceptsValidNestedRequest() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            ReqOrderDTO req = validRequest();
            assertThat(factory.getValidator().validate(req)).isEmpty();
            req.setOrderItems(List.of());
            assertThat(factory.getValidator().validate(req))
                    .anyMatch(v -> v.getPropertyPath().toString().equals("orderItems"));
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(
            doubles = {-91, 91, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void impossibleLatitudeIsRejectedForBothCreationAndPublicQuote(double latitude) {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var order = validRequest();
            order.setDeliveryLatitude(latitude);
            assertThat(factory.getValidator().validate(order))
                    .anyMatch(v -> v.getPropertyPath().toString().equals("deliveryLatitude"));
            var quote = new ReqDeliveryFeeDTO(1L, latitude, 106.0);
            assertThat(factory.getValidator().validate(quote))
                    .anyMatch(v -> v.getPropertyPath().toString().equals("deliveryLatitude"));
        }
    }

    @Test
    void creationBoundsNestedCollectionsAndFreeText() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var req = validRequest();
            req.setDeliveryAddress("x".repeat(2049));
            req.setSpecialInstructions("x".repeat(2001));
            req.setVouchers(java.util.Collections.nCopies(11, new ReqOrderDTO.Voucher(1L)));
            req.setOrderItems(java.util.Collections.nCopies(101, req.getOrderItems().get(0)));
            var paths =
                    factory.getValidator().validate(req).stream()
                            .map(v -> v.getPropertyPath().toString())
                            .toList();
            assertThat(paths)
                    .contains("deliveryAddress", "specialInstructions", "vouchers", "orderItems");
        }
    }

    private ReqOrderDTO validRequest() {
        ReqOrderDTO req = new ReqOrderDTO();
        req.setCustomer(new ReqOrderDTO.Customer(1L));
        req.setRestaurant(new ReqOrderDTO.Restaurant(2L));
        req.setDeliveryAddress("Test address");
        req.setDeliveryLatitude(10.0);
        req.setDeliveryLongitude(106.0);
        req.setDeliveryFee(BigDecimal.TEN);
        req.setOrderItems(
                List.of(
                        new ReqOrderDTO.OrderItem(
                                null, new ReqOrderDTO.OrderItem.Dish(3L), 1, null)));
        return req;
    }
}
