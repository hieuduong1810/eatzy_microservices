package com.eatzy.common.dto;

import java.math.BigDecimal;

public record ReviewStatistics(
        int totalReviews,
        BigDecimal averageRating,
        int oneStar,
        int twoStars,
        int threeStars,
        int fourStars,
        int fiveStars,
        int repliedCount) {}
