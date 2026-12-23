package com.eatzy.restaurant.service;

import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.domain.RestaurantType;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.springframework.beans.BeanUtils;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** A bounded database snapshot, fully materialized before any ranking dependency is called. */
@Service
public class NearbyCandidateReader {
    @PersistenceContext private EntityManager entities;

    @Transactional(readOnly = true)
    public List<Restaurant> read(Specification<Restaurant> specification) {
        var builder = entities.getCriteriaBuilder();
        var query = builder.createQuery(Restaurant.class);
        var root = query.from(Restaurant.class);
        if (specification != null) {
            var predicate = specification.toPredicate(root, query, builder);
            if (predicate != null) query.where(predicate);
        }
        query.select(root).distinct(true).orderBy(builder.asc(root.get("id")));
        // A count query is unnecessary: the next row is sufficient to reject over-broad requests.
        var rows = entities.createQuery(query).setMaxResults(201).getResultList();
        if (rows.size() > 200)
            throw new IllegalArgumentException(
                    "Too many nearby matches; narrow the search keyword or filter");
        return rows.stream()
                .map(
                        restaurant -> {
                            Restaurant snapshot = new Restaurant();
                            BeanUtils.copyProperties(
                                    restaurant,
                                    snapshot,
                                    "dishes",
                                    "dishCategories",
                                    "restaurantTypes");
                            snapshot.setRestaurantTypes(
                                    restaurant.getRestaurantTypes().stream()
                                            .map(
                                                    type ->
                                                            RestaurantType.builder()
                                                                    .id(type.getId())
                                                                    .name(type.getName())
                                                                    .slug(type.getSlug())
                                                                    .image(type.getImage())
                                                                    .displayOrder(
                                                                            type.getDisplayOrder())
                                                                    .build())
                                            .toList());
                            return snapshot;
                        })
                .toList();
    }
}
