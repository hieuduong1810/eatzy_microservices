package com.eatzy.order.dto.request;

import jakarta.validation.constraints.NotNull;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ReqDeliveryFeeDTO {
    @NotNull(message = "Restaurant ID không được để trống")
    @jakarta.validation.constraints.Positive
    private Long restaurantId;

    @NotNull(message = "Delivery latitude không được để trống")
    @jakarta.validation.constraints.DecimalMin("-90")
    @jakarta.validation.constraints.DecimalMax("90")
    private Double deliveryLatitude;

    @NotNull(message = "Delivery longitude không được để trống")
    @jakarta.validation.constraints.DecimalMin("-180")
    @jakarta.validation.constraints.DecimalMax("180")
    private Double deliveryLongitude;
}
