package com.eatzy.restaurant.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.restaurant.domain.Dish;
import com.eatzy.restaurant.domain.DishCategory;
import com.eatzy.restaurant.domain.MenuOption;
import com.eatzy.restaurant.domain.MenuOptionGroup;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.dto.req.ReqDishDTO;
import com.eatzy.restaurant.repository.DishRepository;
import com.eatzy.restaurant.repository.MenuOptionGroupRepository;
import com.eatzy.restaurant.repository.MenuOptionRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
public class DishService {
    private final DishRepository dishRepository;
    private final RestaurantService restaurantService;
    private final DishCategoryService dishCategoryService;
    private final MenuOptionGroupRepository menuOptionGroupRepository;
    private final MenuOptionRepository menuOptionRepository;
    private final org.springframework.beans.factory.ObjectProvider<com.eatzy.restaurant.kafka.RestaurantEventProducer> eventProducer;
    private final com.eatzy.restaurant.ops.service.SoldOutLog soldOut;

    public DishService(
            org.springframework.beans.factory.ObjectProvider<com.eatzy.restaurant.kafka.RestaurantEventProducer> eventProducer,
            DishRepository dishRepository,
            RestaurantService restaurantService,
            DishCategoryService dishCategoryService,
            MenuOptionGroupRepository menuOptionGroupRepository,
            MenuOptionRepository menuOptionRepository,
            com.eatzy.restaurant.ops.service.SoldOutLog soldOut) {
        this.soldOut = soldOut;
        this.dishRepository = dishRepository;
        this.restaurantService = restaurantService;
        this.dishCategoryService = dishCategoryService;
        this.menuOptionGroupRepository = menuOptionGroupRepository;
        this.menuOptionRepository = menuOptionRepository;
        this.eventProducer = eventProducer;
    }

    public boolean existsByNameAndRestaurantId(String name, Long restaurantId) {
        return dishRepository.existsByNameAndRestaurantId(name, restaurantId);
    }

    public Dish getDishById(Long id) {
        Optional<Dish> dishOpt = this.dishRepository.findById(id);
        return dishOpt.orElse(null);
    }

    public List<Dish> getDishesByRestaurantId(Long restaurantId) {
        return this.dishRepository.findByRestaurantId(restaurantId);
    }

    public List<Dish> getDishesByCategoryId(Long categoryId) {
        return this.dishRepository.findByCategoryId(categoryId);
    }

    public Dish createDish(Dish dish) throws IdInvalidException {
        CatalogAccess.createId(dish.getId());
        dish.setPrice(MenuOptionService.validatePrice(dish.getPrice()));
        // check restaurant exists
        if (dish.getRestaurant() != null) {
            Restaurant restaurant =
                    this.restaurantService.getRestaurantById(dish.getRestaurant().getId());
            if (restaurant == null) {
                throw new IdInvalidException(
                        "Restaurant not found with id: " + dish.getRestaurant().getId());
            }

            // check duplicate name in same restaurant
            if (this.existsByNameAndRestaurantId(dish.getName(), restaurant.getId())) {
                throw new IdInvalidException(
                        "Dish name already exists in this restaurant: " + dish.getName());
            }

            dish.setRestaurant(restaurant);
            CatalogAccess.require(restaurant, StoreRight.EDIT_MENU);
        } else {
            throw new IdInvalidException("Restaurant is required");
        }

        // check category exists and belongs to same restaurant
        if (dish.getCategory() != null) {
            DishCategory category =
                    this.dishCategoryService.getDishCategoryById(dish.getCategory().getId());
            if (category == null) {
                throw new IdInvalidException(
                        "Category not found with id: " + dish.getCategory().getId());
            }
            if (!category.getRestaurant().getId().equals(dish.getRestaurant().getId())) {
                throw new IdInvalidException("Category does not belong to this restaurant");
            }
            dish.setCategory(category);
        }

        return dishRepository.save(dish);
    }

    @Transactional(rollbackFor = Exception.class)
    public Dish updateDish(Dish dish) throws IdInvalidException {
        // check id
        Dish currentDish = getDishById(dish.getId());
        if (currentDish == null) {
            throw new IdInvalidException("Dish not found with id: " + dish.getId());
        }

        CatalogAccess.require(currentDish.getRestaurant(), StoreRight.EDIT_MENU);
        dish.setPrice(MenuOptionService.validatePrice(dish.getPrice()));
        // update fields
        if (dish.getName() != null) {
            // check duplicate name if name is changed
            if (!currentDish.getName().equals(dish.getName())) {
                if (this.existsByNameAndRestaurantId(
                        dish.getName(), currentDish.getRestaurant().getId())) {
                    throw new IdInvalidException(
                            "Dish name already exists in this restaurant: " + dish.getName());
                }
            }
            currentDish.setName(dish.getName());
        }
        if (dish.getDescription() != null) {
            currentDish.setDescription(dish.getDescription());
        }
        if (dish.getPrice() != null) {
            currentDish.setPrice(dish.getPrice());
        }
        if (dish.getImageUrl() != null) {
            currentDish.setImageUrl(dish.getImageUrl());
        }
        if (dish.getAvailabilityQuantity() >= 0) {
            int before = currentDish.getAvailabilityQuantity();
            currentDish.setAvailabilityQuantity(dish.getAvailabilityQuantity());
            currentDish.setStockUpdatedAt(java.time.Instant.now());
            publishStock(currentDish, before);
        }
        if (dish.getCategory() != null) {
            DishCategory category =
                    this.dishCategoryService.getDishCategoryById(dish.getCategory().getId());
            if (category == null) {
                throw new IdInvalidException(
                        "Category not found with id: " + dish.getCategory().getId());
            }
            if (!category.getRestaurant().getId().equals(currentDish.getRestaurant().getId())) {
                throw new IdInvalidException("Category does not belong to this restaurant");
            }
            currentDish.setCategory(category);
        }

        currentDish = dishRepository.saveAndFlush(currentDish);
        soldOut.dishesChanged(List.of(currentDish.getId()));
        return currentDish;
    }

    /** Whether the caller works on this dish, or is an administrator. */
    public boolean mayChange(Dish dish) {
        return CatalogAccess.may(dish.getRestaurant(), StoreRight.SET_AVAILABILITY);
    }

    /** Only how many portions are left: also for those who may not change the menu. */
    @Transactional(rollbackFor = Exception.class)
    public Dish setAvailability(Long id, int quantity) throws IdInvalidException {
        if (quantity < 0) throw new IdInvalidException("The number of portions is not valid");
        Dish dish = dishRepository.findLockedByIds(List.of(id)).stream().findFirst()
                .orElseThrow(() -> new IdInvalidException("Dish not found with id: " + id));
        CatalogAccess.require(dish.getRestaurant(), StoreRight.SET_AVAILABILITY);
        int before = dish.getAvailabilityQuantity();
        dish.setAvailabilityQuantity(quantity);
        dish.setStockUpdatedAt(java.time.Instant.now());
        publishStock(dish, before);
        dish = dishRepository.saveAndFlush(dish);
        soldOut.dishesChanged(List.of(id));
        return dish;
    }

    public ResultPaginationDTO getAllDishes(Specification<Dish> spec, Pageable pageable) {
        Page<Dish> page = this.dishRepository.findAll(spec, pageable);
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

    @Transactional(rollbackFor = Exception.class)
    public void deleteDish(Long id) throws IdInvalidException {
        // Serialize deletion with the stock participant using the same dish row lock.
        Dish dish = dishRepository.findLockedByIds(List.of(id)).stream().findFirst()
                .orElseThrow(() -> new IdInvalidException("Dish not found with id: " + id));
        CatalogAccess.require(dish.getRestaurant(), StoreRight.EDIT_MENU);
        if (dishRepository.countStockHistoryProbe(id) > 0) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "Dish has stock history; set stock to zero instead of deleting it");
        }
        dishRepository.delete(dish);
        dishRepository.flush();
    }

    @Transactional(rollbackFor = Exception.class)
    public Dish createDishWithMenuOptions(ReqDishDTO dto) throws IdInvalidException {
        CatalogAccess.createId(dto.getId());
        validateTree(dto, null);
        // Get restaurant from current logged-in owner
        Long ownerId = com.eatzy.common.util.SecurityUtils.getCurrentUserId();
        Restaurant restaurant = this.restaurantService.getRestaurantOf(ownerId);
        if (restaurant == null) {
            throw new IdInvalidException("Restaurant not found for current owner");
        }
        CatalogAccess.require(restaurant, StoreRight.EDIT_MENU);

        // Check duplicate name in restaurant
        if (dto.getName() != null
                && this.existsByNameAndRestaurantId(dto.getName(), restaurant.getId())) {
            throw new IdInvalidException(
                    "Dish name already exists in this restaurant: " + dto.getName());
        }

        // Create new dish
        Dish dish = new Dish();
        dish.setRestaurant(restaurant);
        dish.setName(dto.getName());
        dish.setDescription(dto.getDescription());
        dish.setPrice(dto.getPrice());
        dish.setImageUrl(dto.getImageUrl());
        dish.setAvailabilityQuantity(
                dto.getAvailabilityQuantity() == null ? 0 : dto.getAvailabilityQuantity());

        // Handle category if provided
        if (dto.getCategory() != null && dto.getCategory().getId() != null) {
            DishCategory category =
                    this.dishCategoryService.getDishCategoryById(dto.getCategory().getId());
            if (category == null) {
                throw new IdInvalidException(
                        "Category not found with id: " + dto.getCategory().getId());
            }
            if (!category.getRestaurant().getId().equals(restaurant.getId())) {
                throw new IdInvalidException("Category does not belong to your restaurant");
            }
            dish.setCategory(category);
        }

        // Save dish first
        dish = dishRepository.save(dish);

        // Handle menuOptionGroups
        if (dto.getMenuOptionGroups() != null && !dto.getMenuOptionGroups().isEmpty()) {
            for (ReqDishDTO.MenuOptionGroup groupDTO : dto.getMenuOptionGroups()) {
                MenuOptionGroup group = new MenuOptionGroup();
                group.setDish(dish);
                group.setGroupName(groupDTO.getGroupName());
                group.setMinChoices(groupDTO.getMinChoices());
                group.setMaxChoices(groupDTO.getMaxChoices());
                group = menuOptionGroupRepository.save(group);

                // Handle menuOptions within this group
                if (groupDTO.getMenuOptions() != null && !groupDTO.getMenuOptions().isEmpty()) {
                    for (ReqDishDTO.MenuOptionGroup.MenuOption optionDTO :
                            groupDTO.getMenuOptions()) {
                        MenuOption option = new MenuOption();
                        option.setMenuOptionGroup(group);
                        option.setName(optionDTO.getName());
                        option.setPriceAdjustment(optionDTO.getPriceAdjustment());
                        option.setIsAvailable(
                                optionDTO.getIsAvailable() != null
                                        ? optionDTO.getIsAvailable()
                                        : true);
                        menuOptionRepository.save(option);
                    }
                }
            }
        }

        // Refresh and return the dish
        return getDishById(dish.getId());
    }

    /**
     * Update dish with nested menuOptionGroups and menuOptions Restaurant is automatically
     * determined from current logged-in user (owner) - If group/option id is null -> create new -
     * If group/option id exists -> update - Groups/options not in request will be deleted
     */
    @Transactional(rollbackFor = Exception.class)
    public Dish updateDishWithMenuOptions(ReqDishDTO dto) throws IdInvalidException {
        Dish currentDish = getDishById(dto.getId());
        if (currentDish == null) {
            throw new IdInvalidException("Dish not found with id: " + dto.getId());
        }

        // An administrator edits the persisted restaurant tree; ownership is never taken from input.
        Restaurant restaurant = currentDish.getRestaurant();
        if (!CatalogAccess.isAdmin()) {
            Long ownerId = com.eatzy.common.util.SecurityUtils.getCurrentUserId();
            Restaurant owned = this.restaurantService.getRestaurantOf(ownerId);
            if (owned == null) throw new IdInvalidException("Restaurant not found for current owner");
            if (!restaurant.getId().equals(owned.getId())) {
                throw new IdInvalidException("You can only update dishes in your own restaurant");
            }
        }
        CatalogAccess.require(restaurant, StoreRight.EDIT_MENU);
        validateTree(dto, currentDish);

        // Update basic dish fields
        if (dto.getName() != null) {
            if (!currentDish.getName().equals(dto.getName())) {
                if (this.existsByNameAndRestaurantId(
                        dto.getName(), currentDish.getRestaurant().getId())) {
                    throw new IdInvalidException(
                            "Dish name already exists in this restaurant: " + dto.getName());
                }
            }
            currentDish.setName(dto.getName());
        }
        if (dto.getDescription() != null) {
            currentDish.setDescription(dto.getDescription());
        }
        if (dto.getPrice() != null) {
            currentDish.setPrice(dto.getPrice());
        }
        if (dto.getImageUrl() != null) {
            currentDish.setImageUrl(dto.getImageUrl());
        }
        if (dto.getAvailabilityQuantity() != null) {
            int before = currentDish.getAvailabilityQuantity();
            currentDish.setAvailabilityQuantity(dto.getAvailabilityQuantity());
            currentDish.setStockUpdatedAt(java.time.Instant.now());
            publishStock(currentDish, before);
        }

        // Handle category if provided
        if (dto.getCategory() != null && dto.getCategory().getId() != null) {
            DishCategory category =
                    this.dishCategoryService.getDishCategoryById(dto.getCategory().getId());
            if (category == null) {
                throw new IdInvalidException(
                        "Category not found with id: " + dto.getCategory().getId());
            }
            if (!category.getRestaurant().getId().equals(restaurant.getId())) {
                throw new IdInvalidException("Category does not belong to your restaurant");
            }
            currentDish.setCategory(category);
        }

        // Save dish first to ensure it exists for relationships
        currentDish = dishRepository.saveAndFlush(currentDish);
        if (dto.getAvailabilityQuantity() != null) soldOut.dishesChanged(List.of(currentDish.getId()));

        // Handle menuOptionGroups
        if (dto.getMenuOptionGroups() != null) {
            // Get existing groups from database
            List<MenuOptionGroup> existingGroups =
                    menuOptionGroupRepository.findByDishId(currentDish.getId());
            Set<Long> requestGroupIds = new HashSet<>();

            for (ReqDishDTO.MenuOptionGroup groupDTO : dto.getMenuOptionGroups()) {
                MenuOptionGroup group;

                if (groupDTO.getId() == null) {
                    // Create new group
                    group = new MenuOptionGroup();
                    group.setDish(currentDish);
                } else {
                    // Update existing group
                    requestGroupIds.add(groupDTO.getId());
                    group = menuOptionGroupRepository.findById(groupDTO.getId()).orElse(null);
                    if (group == null) {
                        throw new IdInvalidException(
                                "MenuOptionGroup not found with id: " + groupDTO.getId());
                    }
                }

                if (groupDTO.getGroupName() != null) {
                    group.setGroupName(groupDTO.getGroupName());
                }
                if (groupDTO.getMinChoices() != null) {
                    group.setMinChoices(groupDTO.getMinChoices());
                }
                if (groupDTO.getMaxChoices() != null) {
                    group.setMaxChoices(groupDTO.getMaxChoices());
                }

                group = menuOptionGroupRepository.save(group);

                // Handle menuOptions within this group
                if (groupDTO.getMenuOptions() != null) {
                    List<MenuOption> existingOptions =
                            menuOptionRepository.findByMenuOptionGroupId(group.getId());
                    Set<Long> requestOptionIds = new HashSet<>();

                    for (ReqDishDTO.MenuOptionGroup.MenuOption optionDTO :
                            groupDTO.getMenuOptions()) {
                        MenuOption option;

                        if (optionDTO.getId() == null) {
                            // Create new option
                            option = new MenuOption();
                            option.setMenuOptionGroup(group);
                            option.setIsAvailable(true);
                        } else {
                            // Update existing option
                            requestOptionIds.add(optionDTO.getId());
                            option = menuOptionRepository.findById(optionDTO.getId()).orElse(null);
                            if (option == null) {
                                throw new IdInvalidException(
                                        "MenuOption not found with id: " + optionDTO.getId());
                            }
                        }

                        if (optionDTO.getName() != null) {
                            option.setName(optionDTO.getName());
                        }
                        if (optionDTO.getPriceAdjustment() != null) {
                            option.setPriceAdjustment(optionDTO.getPriceAdjustment());
                        }
                        if (optionDTO.getIsAvailable() != null) {
                            option.setIsAvailable(optionDTO.getIsAvailable());
                        }

                        menuOptionRepository.save(option);
                    }

                    // Delete options not in request
                    for (MenuOption existingOption : existingOptions) {
                        if (!requestOptionIds.contains(existingOption.getId())) {
                            menuOptionRepository.delete(existingOption);
                        }
                    }
                }
            }

            // Delete groups not in request
            for (MenuOptionGroup existingGroup : existingGroups) {
                if (!requestGroupIds.contains(existingGroup.getId())) {
                    // Delete all options in this group first
                    List<MenuOption> groupOptions =
                            menuOptionRepository.findByMenuOptionGroupId(existingGroup.getId());
                    menuOptionRepository.deleteAll(groupOptions);
                    menuOptionGroupRepository.delete(existingGroup);
                }
            }
        }

        // Refresh and return the dish
        return getDishById(currentDish.getId());
    }

    private void validateTree(ReqDishDTO dto, Dish currentDish) throws IdInvalidException {
        CatalogValidation.name(dto.getName(), currentDish == null);
        dto.setPrice(MenuOptionService.validatePrice(dto.getPrice()));
        if (currentDish == null
                && (dto.getName() == null || dto.getName().isBlank() || dto.getPrice() == null))
            throw new IdInvalidException("Dish name and price are required");
        if (dto.getAvailabilityQuantity() != null && dto.getAvailabilityQuantity() < 0)
            throw new IdInvalidException("Availability quantity cannot be negative");
        if (dto.getMenuOptionGroups() == null) return;
        if (dto.getMenuOptionGroups().size() > 30)
            throw new IdInvalidException("Too many option groups");
        Set<Long> groupIds = new HashSet<>();
        Set<Long> optionIds = new HashSet<>();
        for (var requestedGroup : dto.getMenuOptionGroups()) {
            if (requestedGroup == null) throw new IdInvalidException("Option group cannot be null");
            MenuOptionGroup existing = null;
            if (requestedGroup.getId() != null) {
                if (currentDish == null || !groupIds.add(requestedGroup.getId()))
                    throw new IdInvalidException("Invalid or duplicate option group ID");
                existing =
                        menuOptionGroupRepository
                                .findById(requestedGroup.getId())
                                .orElseThrow(
                                        () -> new IdInvalidException("Option group not found"));
                if (existing.getDish() == null
                        || !currentDish.getId().equals(existing.getDish().getId()))
                    throw new IdInvalidException("Option group does not belong to the dish");
            }
            CatalogValidation.name(requestedGroup.getGroupName(), existing == null);
            Integer min =
                    requestedGroup.getMinChoices() != null
                            ? requestedGroup.getMinChoices()
                            : existing == null ? 0 : existing.getMinChoices();
            Integer max =
                    requestedGroup.getMaxChoices() != null
                            ? requestedGroup.getMaxChoices()
                            : existing == null ? 30 : existing.getMaxChoices();
            MenuOptionGroupService.validateChoices(min, max);
            if (requestedGroup.getMenuOptions() == null) continue;
            if (requestedGroup.getMenuOptions().size() > 30)
                throw new IdInvalidException("Too many menu options");
            for (var requestedOption : requestedGroup.getMenuOptions()) {
                if (requestedOption == null)
                    throw new IdInvalidException("Menu option cannot be null");
                requestedOption.setPriceAdjustment(
                        MenuOptionService.validatePrice(requestedOption.getPriceAdjustment()));
                CatalogValidation.name(requestedOption.getName(), requestedOption.getId() == null);
                if (requestedOption.getId() != null) {
                    if (existing == null || !optionIds.add(requestedOption.getId()))
                        throw new IdInvalidException("Invalid or duplicate menu option ID");
                    MenuOption option =
                            menuOptionRepository
                                    .findById(requestedOption.getId())
                                    .orElseThrow(
                                            () -> new IdInvalidException("Menu option not found"));
                    if (option.getMenuOptionGroup() == null
                            || !existing.getId().equals(option.getMenuOptionGroup().getId()))
                        throw new IdInvalidException("Menu option does not belong to the group");
                } else if (requestedOption.getName() == null
                        || requestedOption.getName().isBlank()
                        || requestedOption.getPriceAdjustment() == null) {
                    throw new IdInvalidException("New menu options require a name and price");
                }
            }
        }
    }

    private void publishStock(Dish d, int before) {
        if (d.getRestaurant() != null && d.getAvailabilityQuantity() != before) {
            var producer = eventProducer.getIfAvailable();
            if (producer != null) producer.publishDishStock(d.getId(), d.getRestaurant().getId(), d.getAvailabilityQuantity(),
                    d.getAvailabilityQuantity() - before, "OWNER_SET");
        }
    }
}
