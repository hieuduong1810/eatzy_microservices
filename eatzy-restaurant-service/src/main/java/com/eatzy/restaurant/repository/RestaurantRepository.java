package com.eatzy.restaurant.repository;

import com.eatzy.restaurant.domain.Restaurant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RestaurantRepository
        extends JpaRepository<Restaurant, Long>, JpaSpecificationExecutor<Restaurant> {
    interface CartDisplay {
        Long getId();

        String getName();

        String getAddress();

        String getImageUrl();

        String getStatus();
    }

    @org.springframework.data.jpa.repository.Query(
            "select r.id as id,r.name as name,r.address as address,r.avatarUrl as imageUrl,r.status"
                    + " as status from Restaurant r where r.id in :ids")
    java.util.List<CartDisplay> cartDisplay(
            @org.springframework.data.repository.query.Param("ids") java.util.List<Long> ids);

    interface OrderDisplay {
        Long getId();

        String getName();

        String getSlug();

        String getAddress();

        String getImageUrl();

        java.math.BigDecimal getLatitude();

        java.math.BigDecimal getLongitude();
    }

    @org.springframework.data.jpa.repository.Query(
            "select r.id as id,r.name as name,r.slug as slug,r.address as address,r.avatarUrl as"
                    + " imageUrl,r.latitude as latitude,r.longitude as longitude from Restaurant r"
                    + " where r.id in :ids")
    java.util.List<OrderDisplay> orderDisplay(
            @org.springframework.data.repository.query.Param("ids") java.util.List<Long> ids);

    boolean existsByName(String name);

    boolean existsBySlug(String slug);

    Optional<Restaurant> findBySlug(String slug);

    Optional<Restaurant> findByOwnerId(Long ownerId);

    /** The store somebody owns or works for. */
    @org.springframework.data.jpa.repository.Query(
            "select r from Restaurant r where r.ownerId=:userId or r.id in (select s.restaurantId from"
                    + " RestaurantStaff s where s.userId=:userId and s.active=true)")
    Optional<Restaurant> findByMember(
            @org.springframework.data.repository.query.Param("userId") Long userId);

    Optional<Restaurant> findByName(String name);
}
