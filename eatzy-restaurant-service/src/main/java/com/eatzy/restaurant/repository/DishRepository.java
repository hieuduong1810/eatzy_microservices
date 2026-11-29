package com.eatzy.restaurant.repository;

import com.eatzy.restaurant.domain.Dish;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DishRepository extends JpaRepository<Dish, Long>, JpaSpecificationExecutor<Dish> {
    interface CartDisplay {
        Long getId();

        Long getRestaurantId();

        String getName();

        java.math.BigDecimal getPrice();

        String getImageUrl();
    }

    @org.springframework.data.jpa.repository.Query(
            "select d.id as id,d.restaurant.id as restaurantId,d.name as name,d.price as"
                    + " price,d.imageUrl as imageUrl from Dish d where d.id in :ids")
    java.util.List<CartDisplay> cartDisplay(
            @org.springframework.data.repository.query.Param("ids") java.util.List<Long> ids);

    interface OrderDisplay {
        Long getId();

        String getName();

        java.math.BigDecimal getPrice();
    }

    @org.springframework.data.jpa.repository.Query(
            "select d.id as id,d.name as name,d.price as price from Dish d where d.id in :ids")
    List<OrderDisplay> orderDisplay(
            @org.springframework.data.repository.query.Param("ids") List<Long> ids);

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query(
            "select d from Dish d where d.id in :ids order by d.id")
    List<Dish> findLockedByIds(java.util.Collection<Long> ids);

    @org.springframework.data.jpa.repository.Query(
            value = "select count(*) from (select 1 from stock_reservation_items where dish_id=:dishId limit 1) receipt",
            nativeQuery = true)
    long countStockHistoryProbe(@org.springframework.data.repository.query.Param("dishId") Long dishId);

    List<Dish> findByRestaurantId(Long restaurantId);

    List<Dish> findByRestaurantId(
            Long restaurantId, org.springframework.data.domain.Pageable pageable);

    List<Dish> findByCategoryId(Long categoryId);

    boolean existsByNameAndRestaurantId(String name, Long restaurantId);
}
