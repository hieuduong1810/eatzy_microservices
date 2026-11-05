package com.eatzy.cart.repository;

import com.eatzy.cart.domain.Cart;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CartRepository extends JpaRepository<Cart, Long>, JpaSpecificationExecutor<Cart> {
    @org.springframework.data.jpa.repository.Query("select c.customerId from Cart c where c.id=:id")
    Optional<Long> ownerId(@org.springframework.data.repository.query.Param("id") Long id);

    interface ReadBounds {
        long getItems();

        long getOptions();
    }

    @org.springframework.data.jpa.repository.Query(
            value =
                    """
      select (select count(*) from (select i.cart_item_id from cart_items i where i.cart_id in :ids limit 1001) bounded_items) as items,
      (select count(*) from (select o.cart_option_id from cart_item_options o join cart_items i on i.cart_item_id=o.cart_item_id where i.cart_id in :ids limit 5001) bounded_options) as options
      """,
            nativeQuery = true)
    ReadBounds readBounds(@org.springframework.data.repository.query.Param("ids") List<Long> ids);

    List<Cart> findByCustomerId(Long customerId);

    List<Cart> findByCustomerIdOrderByIdDesc(Long customerId);

    List<Cart> findByRestaurantId(Long restaurantId);

    Optional<Cart> findByCustomerIdAndRestaurantId(Long customerId, Long restaurantId);
}
