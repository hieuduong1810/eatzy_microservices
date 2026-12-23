package com.eatzy.restaurant.repository;

import com.eatzy.restaurant.domain.MenuOption;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MenuOptionRepository
        extends JpaRepository<MenuOption, Long>, JpaSpecificationExecutor<MenuOption> {
    interface CartDisplay {
        Long getId();

        Long getDishId();

        String getName();

        java.math.BigDecimal getPriceAdjustment();
    }

    @org.springframework.data.jpa.repository.Query(
            "select o.id as id,o.menuOptionGroup.dish.id as dishId,o.name as name,o.priceAdjustment"
                    + " as priceAdjustment from MenuOption o where o.id in :ids")
    java.util.List<CartDisplay> cartDisplay(
            @org.springframework.data.repository.query.Param("ids") java.util.List<Long> ids);

    List<MenuOption> findByMenuOptionGroupId(Long groupId);

    List<MenuOption> findByMenuOptionGroupIdIn(
            java.util.Collection<Long> groupIds, org.springframework.data.domain.Pageable pageable);
}
