package com.eatzy.order.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import lombok.*;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ReqOrderDTO {

    @NotNull(message = "The customer is missing")
    @Valid
    private Customer customer;

    @NotNull(message = "Choose a store")
    @Valid
    private Restaurant restaurant;

    private Driver driver;

    @jakarta.validation.constraints.Size(max = 10)
    private List<@NotNull @Valid Voucher> vouchers;

    private String orderStatus;

    @NotBlank(message = "Enter a delivery address")
    @jakarta.validation.constraints.Size(max = 2048)
    private String deliveryAddress;

    @NotNull(message = "The delivery address needs a position on the map")
    @jakarta.validation.constraints.DecimalMin("-90")
    @jakarta.validation.constraints.DecimalMax("90")
    private Double deliveryLatitude;

    @NotNull(message = "The delivery address needs a position on the map")
    @jakarta.validation.constraints.DecimalMin("-180")
    @jakarta.validation.constraints.DecimalMax("180")
    private Double deliveryLongitude;

    @jakarta.validation.constraints.Size(max = 2000)
    private String specialInstructions;

    private BigDecimal subtotal;

    @NotNull(message = "The delivery fee is missing")
    private BigDecimal deliveryFee;

    private BigDecimal totalAmount;

    private String paymentMethod;
    private String paymentStatus;

    @NotEmpty(message = "The order has no dishes")
    @jakarta.validation.constraints.Size(max = 100)
    private List<@NotNull @Valid OrderItem> orderItems;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Customer {
        @NotNull(message = "The customer is missing")
        @Positive
        private Long id;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Restaurant {
        @NotNull(message = "Choose a store")
        @Positive
        private Long id;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Driver {
        private Long id;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Voucher {
        @NotNull @Positive private Long id;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OrderItem {
        private Long id;

        @NotNull(message = "The dish is missing")
        @Valid
        private Dish dish;

        @NotNull(message = "The quantity is missing")
        @Positive(message = "The quantity must be more than 0")
        @jakarta.validation.constraints.Max(100)
        private Integer quantity;

        @jakarta.validation.constraints.Size(max = 30)
        private List<@NotNull @Valid OrderItemOption> orderItemOptions;

        @Getter
        @Setter
        @NoArgsConstructor
        @AllArgsConstructor
        public static class Dish {
            @NotNull(message = "The dish is missing")
            @Positive
            private Long id;
        }

        @Getter
        @Setter
        @NoArgsConstructor
        @AllArgsConstructor
        public static class OrderItemOption {
            private Long id;

            @NotNull(message = "The option is missing")
            @Valid
            private MenuOption menuOption;

            @Getter
            @Setter
            @NoArgsConstructor
            @AllArgsConstructor
            public static class MenuOption {
                @NotNull(message = "The option is missing")
                @Positive
                private Long id;
            }
        }
    }
}
