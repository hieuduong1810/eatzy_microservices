package com.eatzy.restaurant.repository;

import com.eatzy.restaurant.domain.RestaurantType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RestaurantTypeRepository
        extends JpaRepository<RestaurantType, Long>, JpaSpecificationExecutor<RestaurantType> {
    boolean existsBySlug(String slug);

    boolean existsBySlugAndIdNot(String slug, Long id);

    List<RestaurantType> findByIdIn(List<Long> ids);
}
