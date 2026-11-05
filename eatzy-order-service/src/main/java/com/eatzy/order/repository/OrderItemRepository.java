package com.eatzy.order.repository;

import com.eatzy.order.domain.OrderItem;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OrderItemRepository
        extends JpaRepository<OrderItem, Long>, JpaSpecificationExecutor<OrderItem> {
    interface DishSales {
        Long getDishId();

        Long getQuantity();

        java.math.BigDecimal getRevenue();
    }

    @org.springframework.data.jpa.repository.Query(
            "select i.dishId as dishId,sum(i.quantity) as quantity,sum(i.priceAtPurchase) as"
                + " revenue from OrderItem i where i.order.restaurantId=:restaurantId and"
                + " i.order.orderStatus='DELIVERED' group by i.dishId")
    List<DishSales> dishSales(Long restaurantId);

    List<OrderItem> findByOrderId(Long orderId);

    List<OrderItem> findByDishId(Long dishId);
}
