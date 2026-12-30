package com.eatzy.restaurant.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.restaurant.domain.MenuOption;
import com.eatzy.restaurant.domain.MenuOptionGroup;
import com.eatzy.restaurant.repository.MenuOptionGroupRepository;
import com.eatzy.restaurant.repository.MenuOptionRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class MenuOptionService {
    private final MenuOptionRepository menuOptionRepository;
    private final MenuOptionGroupRepository menuOptionGroupRepository;

    public MenuOptionService(
            MenuOptionRepository menuOptionRepository,
            MenuOptionGroupRepository menuOptionGroupRepository) {
        this.menuOptionRepository = menuOptionRepository;
        this.menuOptionGroupRepository = menuOptionGroupRepository;
    }

    public MenuOption getMenuOptionById(Long id) {
        Optional<MenuOption> menuOptionOpt = this.menuOptionRepository.findById(id);
        return menuOptionOpt.orElse(null);
    }

    public List<MenuOption> getMenuOptionsByGroupId(Long groupId) {
        return this.menuOptionRepository.findByMenuOptionGroupId(groupId);
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public MenuOption createMenuOption(MenuOption menuOption) throws IdInvalidException {
        CatalogAccess.createId(menuOption.getId());
        CatalogValidation.name(menuOption.getName(), true);
        menuOption.setPriceAdjustment(
                CatalogValidation.money(menuOption.getPriceAdjustment(), true));
        if (menuOption.getIsAvailable() == null) menuOption.setIsAvailable(true);
        // check menu option group exists
        if (menuOption.getMenuOptionGroup() != null) {
            MenuOptionGroup group =
                    this.menuOptionGroupRepository
                            .findById(menuOption.getMenuOptionGroup().getId())
                            .orElse(null);
            if (group == null) {
                throw new IdInvalidException(
                        "Menu option group not found with id: "
                                + menuOption.getMenuOptionGroup().getId());
            }
            menuOption.setMenuOptionGroup(group);
            CatalogAccess.require(group.getDish().getRestaurant(), StoreRight.EDIT_MENU);
        } else {
            throw new IdInvalidException("Menu option group is required");
        }

        return menuOptionRepository.save(menuOption);
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public MenuOption updateMenuOption(MenuOption menuOption) throws IdInvalidException {
        CatalogValidation.name(menuOption.getName(), false);
        // check id
        MenuOption currentMenuOption = getMenuOptionById(menuOption.getId());
        if (currentMenuOption == null) {
            throw new IdInvalidException("Menu option not found with id: " + menuOption.getId());
        }

        CatalogAccess.require(currentMenuOption.getMenuOptionGroup().getDish().getRestaurant(), StoreRight.EDIT_MENU);
        menuOption.setPriceAdjustment(validatePrice(menuOption.getPriceAdjustment()));
        if (menuOption.getName() != null) {
            currentMenuOption.setName(menuOption.getName());
        }
        if (menuOption.getPriceAdjustment() != null) {
            currentMenuOption.setPriceAdjustment(menuOption.getPriceAdjustment());
        }
        if (menuOption.getIsAvailable() != null) {
            currentMenuOption.setIsAvailable(menuOption.getIsAvailable());
        }
        if (menuOption.getMenuOptionGroup() != null) {
            MenuOptionGroup group =
                    this.menuOptionGroupRepository
                            .findById(menuOption.getMenuOptionGroup().getId())
                            .orElse(null);
            if (group == null) {
                throw new IdInvalidException(
                        "Menu option group not found with id: "
                                + menuOption.getMenuOptionGroup().getId());
            }
            currentMenuOption.setMenuOptionGroup(group);
            CatalogAccess.require(group.getDish().getRestaurant(), StoreRight.EDIT_MENU);
        }

        return menuOptionRepository.save(currentMenuOption);
    }

    public ResultPaginationDTO getAllMenuOptions(
            Specification<MenuOption> spec, Pageable pageable) {
        Page<MenuOption> page = this.menuOptionRepository.findAll(spec, pageable);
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

    public void deleteMenuOption(Long id) {
        MenuOption option = getMenuOptionById(id);
        CatalogAccess.require(
                option == null ? null : option.getMenuOptionGroup().getDish().getRestaurant(), StoreRight.EDIT_MENU);
        this.menuOptionRepository.deleteById(id);
    }

    static java.math.BigDecimal validatePrice(java.math.BigDecimal price) {
        return CatalogValidation.money(price, false);
    }
}
