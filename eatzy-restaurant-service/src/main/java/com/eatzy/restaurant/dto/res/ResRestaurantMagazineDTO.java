package com.eatzy.restaurant.dto.res;

import java.math.BigDecimal;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class ResRestaurantMagazineDTO {
    private Long id;
    private String name;
    private String slug;
    private String address;
    private String description;
    private String avatarUrl;
    private String coverImageUrl;
    private Integer oneStarCount;
    private Integer twoStarCount;
    private Integer threeStarCount;
    private Integer fourStarCount;
    private Integer fiveStarCount;
    private BigDecimal averageRating;
    private BigDecimal distance;
    private List<Category> category;

    // Personalized ranking scores (optional - only set if user is logged in)
    private Double typeScore; // S_Type (40%)
    private Double loyaltyScore; // S_Quen (30%)
    private Double distanceScore; // S_Gan (20%)
    private Double qualityScore; // S_Ngon (10%)
    private Double finalScore; // Total weighted score

    /** Orders delivered so far. Null when the order service did not answer. */
    private Long totalOrders;
    /** The cheapest dish that can be ordered; of the dishes searched for, when there are any. */
    private BigDecimal lowestPrice;

    @Getter
    @Setter
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Category {
        private Long id;
        private String name;
        private List<Dish> dishes;

        @Getter
        @Setter
        @AllArgsConstructor
        @NoArgsConstructor
        public static class Dish {
            private Long id;
            private String name;
            private String description;
            private BigDecimal price;
            private String imageUrl;
        }
    }
}
