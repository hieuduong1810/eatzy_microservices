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

    @NotNull(message = "Customer không được để trống")
    @Valid
    private Customer customer;

    @NotNull(message = "Restaurant không được để trống")
    @Valid
    private Restaurant restaurant;

    private Driver driver;

    @jakarta.validation.constraints.Size(max = 10)
    private List<@NotNull @Valid Voucher> vouchers;

    private String orderStatus;

    @NotBlank(message = "Địa chỉ giao hàng không được để trống")
    @jakarta.validation.constraints.Size(max = 2048)
    private String deliveryAddress;

    @NotNull(message = "Latitude không được để trống")
    @jakarta.validation.constraints.DecimalMin("-90")
    @jakarta.validation.constraints.DecimalMax("90")
    private Double deliveryLatitude;

    @NotNull(message = "Longitude không được để trống")
    @jakarta.validation.constraints.DecimalMin("-180")
    @jakarta.validation.constraints.DecimalMax("180")
    private Double deliveryLongitude;

    @jakarta.validation.constraints.Size(max = 2000)
    private String specialInstructions;

    private BigDecimal subtotal;

    @NotNull(message = "Delivery fee không được để trống")
    private BigDecimal deliveryFee;

    private BigDecimal totalAmount;

    private String paymentMethod;
    private String paymentStatus;

    @NotEmpty(message = "Order items không được để trống")
    @jakarta.validation.constraints.Size(max = 100)
    private List<@NotNull @Valid OrderItem> orderItems;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Customer {
        @NotNull(message = "Customer ID không được để trống")
        @Positive
        private Long id;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Restaurant {
        @NotNull(message = "Restaurant ID không được để trống")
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

        @NotNull(message = "Dish không được để trống")
        @Valid
        private Dish dish;

        @NotNull(message = "Quantity không được để trống")
        @Positive(message = "Quantity phải lớn hơn 0")
        @jakarta.validation.constraints.Max(100)
        private Integer quantity;

        @jakarta.validation.constraints.Size(max = 30)
        private List<@NotNull @Valid OrderItemOption> orderItemOptions;

        @Getter
        @Setter
        @NoArgsConstructor
        @AllArgsConstructor
        public static class Dish {
            @NotNull(message = "Dish ID không được để trống")
            @Positive
            private Long id;
        }

        @Getter
        @Setter
        @NoArgsConstructor
        @AllArgsConstructor
        public static class OrderItemOption {
            private Long id;

            @NotNull(message = "Menu Option không được để trống")
            @Valid
            private MenuOption menuOption;

            @Getter
            @Setter
            @NoArgsConstructor
            @AllArgsConstructor
            public static class MenuOption {
                @NotNull(message = "Menu Option ID không được để trống")
                @Positive
                private Long id;
            }
        }
    }
}
