package com.eatzy.restaurant.repository;

import com.eatzy.restaurant.domain.Dish;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DishRepository extends JpaRepository<Dish, Long>, JpaSpecificationExecutor<Dish> {
    interface MagazineDish {
        Long getId();
        Long getRestaurantId();
        Long getCategoryId();
        String getCategoryName();
        String getName();
        String getDescription();
        java.math.BigDecimal getPrice();
        String getImageUrl();
    }

    @Query(value = """
            select id, restaurantId, categoryId, categoryName, name, description, price, imageUrl
            from (
                select d.id, d.restaurant_id as restaurantId, c.id as categoryId,
                       c.name as categoryName, d.name, d.description, d.price, d.image_url as imageUrl,
                       row_number() over (partition by d.restaurant_id order by
                           case when d.name collate utf8mb4_unicode_520_ci like :loose
                               and lower(d.name) like :exact then 0 else 1 end,
                           case when d.availability_quantity > 0 then 0 else 1 end,
                           coalesce(c.display_order, 2147483647), c.id, d.id) as menuRank
                from dishes d left join dish_categories c
                    on c.id = d.category_id and c.restaurant_id = d.restaurant_id
                where d.restaurant_id in (:restaurantIds)
            ) as ranked
            where menuRank <= 10
            order by restaurantId, menuRank
            """, nativeQuery = true)
    List<MagazineDish> magazineDishes(@Param("restaurantIds") List<Long> restaurantIds, @Param("loose") String loose, @Param("exact") String exact);

    interface LowestPrice {
        Long getRestaurantId();

        java.math.BigDecimal getPrice();
    }

    @Query(value = """
            select d.restaurant_id as restaurantId,
                   coalesce(min(case when d.name collate utf8mb4_unicode_520_ci like :loose
                                      and lower(d.name) like :exact then d.price end), min(d.price)) as price
            from dishes d
            where d.restaurant_id in (:restaurantIds) and d.availability_quantity > 0 and d.price > 0
            group by d.restaurant_id
            """, nativeQuery = true)
    List<LowestPrice> lowestPrices(@Param("restaurantIds") List<Long> restaurantIds, @Param("loose") String loose, @Param("exact") String exact);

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
