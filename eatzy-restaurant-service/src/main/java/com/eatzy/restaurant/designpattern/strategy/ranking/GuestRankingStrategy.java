package com.eatzy.restaurant.designpattern.strategy.ranking;

import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.dto.res.ResRestaurantMagazineDTO;
import com.eatzy.restaurant.mapper.RestaurantMapper;
import com.eatzy.restaurant.service.DrivingDistanceBatch;
import com.eatzy.restaurant.service.RankingRadius;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Component
@Slf4j
public class GuestRankingStrategy implements RankingStrategy {

    private final RestaurantMapper restaurantMapper;
    private final DrivingDistanceBatch distances;
    private final RankingRadius radius;

    public GuestRankingStrategy(RestaurantMapper restaurantMapper, DrivingDistanceBatch distances, RankingRadius radius) {
        this.restaurantMapper = restaurantMapper;
        this.distances = distances;
        this.radius = radius;
    }

    @Override
    public List<ResRestaurantMagazineDTO> calculateAndSort(
            List<Restaurant> restaurants, BigDecimal userLat, BigDecimal userLng, Long userId) {
        List<ResRestaurantMagazineDTO> results = new ArrayList<>();

        BigDecimal maxDistanceKm = radius.km();
        var routeDistances = distances.lookup(restaurants, userLat, userLng);

        for (Restaurant r : restaurants) {
            if (r.getLatitude() == null || r.getLongitude() == null) {
                continue;
            }

            BigDecimal distance = routeDistances.get(r.getId());

            // Neu khong the lay duoc khoang cach hoac vuot qua khoang cach toi da thi bo
            // qua
            if (distance == null || distance.compareTo(maxDistanceKm) > 0) {
                continue;
            }

            ResRestaurantMagazineDTO dto = restaurantMapper.convertToRankingDTO(r);
            dto.setDistance(distance);

            // Tinh S_Ngon (Quality Score) cho Guest
            double qualityScore =
                    r.getAverageRating() != null ? r.getAverageRating().doubleValue() * 20.0 : 0.0;
            dto.setQualityScore(qualityScore);

            results.add(dto);
        }

        // Sap xep tang dan theo khoang cach (gan nhat len dau)
        results.sort(
                Comparator.comparing(
                        ResRestaurantMagazineDTO::getDistance,
                        Comparator.nullsLast(Comparator.naturalOrder())));

        log.info("GuestRankingStrategy: processed {} restaurants", results.size());
        return results;
    }
}
