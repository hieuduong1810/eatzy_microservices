package com.eatzy.order.dto.request;

import jakarta.validation.constraints.NotNull;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ReqDeliveryFeeDTO {
    @NotNull(message = "Choose a store")
    @jakarta.validation.constraints.Positive
    private Long restaurantId;

    @NotNull(message = "The delivery address needs a position on the map")
    @jakarta.validation.constraints.DecimalMin("-90")
    @jakarta.validation.constraints.DecimalMax("90")
    private Double deliveryLatitude;

    @NotNull(message = "The delivery address needs a position on the map")
    @jakarta.validation.constraints.DecimalMin("-180")
    @jakarta.validation.constraints.DecimalMax("180")
    private Double deliveryLongitude;
}
