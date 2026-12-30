package com.eatzy.restaurant.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.restaurant.domain.Dish;
import com.eatzy.restaurant.domain.MenuOptionGroup;
import com.eatzy.restaurant.repository.DishRepository;
import com.eatzy.restaurant.repository.MenuOptionGroupRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class MenuOptionGroupService {
    private final MenuOptionGroupRepository menuOptionGroupRepository;
    private final DishRepository dishRepository;

    public MenuOptionGroupService(
            MenuOptionGroupRepository menuOptionGroupRepository, DishRepository dishRepository) {
        this.menuOptionGroupRepository = menuOptionGroupRepository;
        this.dishRepository = dishRepository;
    }

    public MenuOptionGroup getMenuOptionGroupById(Long id) {
        Optional<MenuOptionGroup> menuOptionGroupOpt = this.menuOptionGroupRepository.findById(id);
        return menuOptionGroupOpt.orElse(null);
    }

    public List<MenuOptionGroup> getMenuOptionGroupsByDishId(Long dishId) {
        return this.menuOptionGroupRepository.findByDishId(dishId);
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public MenuOptionGroup createMenuOptionGroup(MenuOptionGroup menuOptionGroup)
            throws IdInvalidException {
        CatalogAccess.createId(menuOptionGroup.getId());
        CatalogValidation.name(menuOptionGroup.getGroupName(), true);
        validateChoices(menuOptionGroup.getMinChoices(), menuOptionGroup.getMaxChoices());
        // check dish exists
        if (menuOptionGroup.getDish() != null) {
            Dish dish =
                    this.dishRepository.findById(menuOptionGroup.getDish().getId()).orElse(null);
            if (dish == null) {
                throw new IdInvalidException(
                        "Dish not found with id: " + menuOptionGroup.getDish().getId());
            }
            menuOptionGroup.setDish(dish);
            CatalogAccess.require(dish.getRestaurant(), StoreRight.EDIT_MENU);
        } else {
            throw new IdInvalidException("Dish is required");
        }

        return menuOptionGroupRepository.save(menuOptionGroup);
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public MenuOptionGroup updateMenuOptionGroup(MenuOptionGroup menuOptionGroup)
            throws IdInvalidException {
        CatalogValidation.name(menuOptionGroup.getGroupName(), false);
        // check id
        MenuOptionGroup currentMenuOptionGroup = getMenuOptionGroupById(menuOptionGroup.getId());
        if (currentMenuOptionGroup == null) {
            throw new IdInvalidException(
                    "Menu option group not found with id: " + menuOptionGroup.getId());
        }

        CatalogAccess.require(currentMenuOptionGroup.getDish().getRestaurant(), StoreRight.EDIT_MENU);
        validateChoices(
                menuOptionGroup.getMinChoices() == null
                        ? currentMenuOptionGroup.getMinChoices()
                        : menuOptionGroup.getMinChoices(),
                menuOptionGroup.getMaxChoices() == null
                        ? currentMenuOptionGroup.getMaxChoices()
                        : menuOptionGroup.getMaxChoices());
        if (menuOptionGroup.getGroupName() != null) {
            currentMenuOptionGroup.setGroupName(menuOptionGroup.getGroupName());
        }
        if (menuOptionGroup.getMinChoices() != null) {
            currentMenuOptionGroup.setMinChoices(menuOptionGroup.getMinChoices());
        }
        if (menuOptionGroup.getMaxChoices() != null) {
            currentMenuOptionGroup.setMaxChoices(menuOptionGroup.getMaxChoices());
        }
        if (menuOptionGroup.getDish() != null) {
            Dish dish =
                    this.dishRepository.findById(menuOptionGroup.getDish().getId()).orElse(null);
            if (dish == null) {
                throw new IdInvalidException(
                        "Dish not found with id: " + menuOptionGroup.getDish().getId());
            }
            currentMenuOptionGroup.setDish(dish);
            CatalogAccess.require(dish.getRestaurant(), StoreRight.EDIT_MENU);
        }

        return menuOptionGroupRepository.save(currentMenuOptionGroup);
    }

    public ResultPaginationDTO getAllMenuOptionGroups(
            Specification<MenuOptionGroup> spec, Pageable pageable) {
        Page<MenuOptionGroup> page = this.menuOptionGroupRepository.findAll(spec, pageable);
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);
        result.setResult(page.getContent());
        return result;
    }

    public void deleteMenuOptionGroup(Long id) {
        MenuOptionGroup group = getMenuOptionGroupById(id);
        CatalogAccess.require(group == null ? null : group.getDish().getRestaurant(), StoreRight.EDIT_MENU);
        this.menuOptionGroupRepository.deleteById(id);
    }

    static void validateChoices(Integer min, Integer max) {
        if (min != null && min < 0
                || max != null && (max < 0 || max > 30)
                || min != null && max != null && min > max)
            throw new IllegalArgumentException("Invalid menu group choice range");
    }
}
