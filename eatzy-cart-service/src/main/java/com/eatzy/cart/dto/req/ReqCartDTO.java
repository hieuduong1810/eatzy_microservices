package com.eatzy.cart.dto.req;

import jakarta.validation.constraints.NotNull;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReqCartDTO {

    @jakarta.validation.Valid
    @NotNull(message = "Restaurant parameter cannot be null")
    private Restaurant restaurant;

    @jakarta.validation.Valid
    @jakarta.validation.constraints.Size(max = 100)
    private List<@NotNull CartItem> cartItems;

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Restaurant {
        @NotNull(message = "Restaurant ID cannot be null")
        @jakarta.validation.constraints.Positive
        private Long id;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CartItem {
        @jakarta.validation.constraints.Positive private Long id;

        @jakarta.validation.Valid
        @NotNull(message = "Dish parameter cannot be null")
        private Dish dish;

        @jakarta.validation.constraints.Min(1)
        @jakarta.validation.constraints.Max(100)
        @NotNull(message = "Quantity cannot be null")
        private Integer quantity;

        @jakarta.validation.Valid
        @jakarta.validation.constraints.Size(max = 30)
        private List<@NotNull CartItemOption> cartItemOptions;

        @Getter
        @Setter
        @Builder
        @NoArgsConstructor
        @AllArgsConstructor
        public static class Dish {
            @NotNull(message = "Dish ID cannot be null")
            @jakarta.validation.constraints.Positive
            private Long id;
        }

        @Getter
        @Setter
        @Builder
        @NoArgsConstructor
        @AllArgsConstructor
        public static class CartItemOption {
            @jakarta.validation.constraints.Positive private Long id;

            @jakarta.validation.Valid
            @NotNull(message = "Menu Option parameter cannot be null")
            private MenuOption menuOption;

            @Getter
            @Setter
            @Builder
            @NoArgsConstructor
            @AllArgsConstructor
            public static class MenuOption {
                @NotNull(message = "Menu Option ID cannot be null")
                @jakarta.validation.constraints.Positive
                private Long id;
            }
        }
    }
}
