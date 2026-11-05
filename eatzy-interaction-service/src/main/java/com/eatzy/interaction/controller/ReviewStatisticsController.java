package com.eatzy.interaction.controller;

import com.eatzy.common.dto.ReviewStatistics;
import com.eatzy.interaction.repository.ReviewRepository;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.*;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/reviews/internal/statistics")
public class ReviewStatisticsController {
    private final ReviewRepository reviews;

    public ReviewStatisticsController(ReviewRepository reviews) {
        this.reviews = reviews;
    }

    @GetMapping
    @PreAuthorize("hasRole('INTERNAL_RESTAURANT')")
    public ReviewStatistics statistics(
            @RequestParam Long targetId,
            @RequestParam(required = false) Instant startDate,
            @RequestParam(required = false) Instant endDate) {
        if (targetId == null
                || targetId <= 0
                || (startDate == null) != (endDate == null)
                || (startDate != null && startDate.isAfter(endDate)))
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Invalid review report range");
        int[] stars = new int[6];
        long total = 0, replied = 0, weighted = 0;
        for (var row :
                reviews.statistics(
                        "restaurant",
                        targetId,
                        startDate == null ? Instant.EPOCH : startDate,
                        endDate == null ? Instant.now() : endDate)) {
            if (row.getRating() == null || row.getRating() < 1 || row.getRating() > 5) continue;
            stars[row.getRating()] = Math.toIntExact(row.getTotal());
            total += row.getTotal();
            replied += row.getReplied();
            weighted += (long) row.getRating() * row.getTotal();
        }
        BigDecimal average =
                total == 0
                        ? BigDecimal.ZERO
                        : BigDecimal.valueOf(weighted)
                                .divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
        return new ReviewStatistics(
                Math.toIntExact(total),
                average,
                stars[1],
                stars[2],
                stars[3],
                stars[4],
                stars[5],
                Math.toIntExact(replied));
    }
}
