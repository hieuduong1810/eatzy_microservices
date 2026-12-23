package com.eatzy.restaurant.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.restaurant.domain.RestaurantType;
import com.eatzy.restaurant.dto.request.RestaurantTypeWriteRequest;
import com.eatzy.restaurant.repository.RestaurantTypeRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class RestaurantTypeService {
    private final RestaurantTypeRepository restaurantTypeRepository;

    public RestaurantTypeService(RestaurantTypeRepository restaurantTypeRepository) {
        this.restaurantTypeRepository = restaurantTypeRepository;
    }

    public RestaurantType getRestaurantTypeById(Long id) {
        Optional<RestaurantType> restaurantTypeOpt = this.restaurantTypeRepository.findById(id);
        if (restaurantTypeOpt.isPresent()) {
            return restaurantTypeOpt.get();
        }
        return null;
    }

    public boolean checkRestaurantTypeExists(String slug) {
        return restaurantTypeRepository.existsBySlug(slug);
    }

    @Transactional(rollbackFor = Exception.class)
    public RestaurantType createRestaurantType(RestaurantTypeWriteRequest restaurantType)
            throws IdInvalidException {
        CatalogAccess.admin();
        CatalogAccess.createId(restaurantType.getId());
        validateSlug(restaurantType.getSlug());
        if (checkRestaurantTypeExists(restaurantType.getSlug()))
            throw new IdInvalidException(
                    "Restaurant type already exists with slug: " + restaurantType.getSlug());
        return restaurantTypeRepository.saveAndFlush(
                RestaurantType.builder()
                        .name(restaurantType.getName())
                        .slug(restaurantType.getSlug())
                        .image(restaurantType.getImage())
                        .displayOrder(
                                restaurantType.getDisplayOrder() == null
                                        ? 0
                                        : restaurantType.getDisplayOrder())
                        .build());
    }

    @Transactional(rollbackFor = Exception.class)
    public RestaurantType updateRestaurantType(RestaurantTypeWriteRequest restaurantType)
            throws IdInvalidException {
        CatalogAccess.admin();
        if (restaurantType.getId() == null || restaurantType.getId() <= 0)
            throw new IllegalArgumentException("Restaurant type id is required");
        // check id
        RestaurantType currentRestaurantType = getRestaurantTypeById(restaurantType.getId());
        if (currentRestaurantType == null) {
            throw new IdInvalidException(
                    "Restaurant type not found with id: " + restaurantType.getId());
        }

        if (restaurantType.getSlug() != null) {
            validateSlug(restaurantType.getSlug());
            if (!restaurantType.getSlug().equals(currentRestaurantType.getSlug())
                    && restaurantTypeRepository.existsBySlugAndIdNot(
                            restaurantType.getSlug(), currentRestaurantType.getId()))
                throw new IdInvalidException(
                        "Restaurant type already exists with slug: " + restaurantType.getSlug());
            currentRestaurantType.setSlug(restaurantType.getSlug());
        }
        if (restaurantType.getName() != null) {
            currentRestaurantType.setName(restaurantType.getName());
        }
        if (restaurantType.getImage() != null) {
            currentRestaurantType.setImage(restaurantType.getImage());
        }
        if (restaurantType.getDisplayOrder() != null) {
            currentRestaurantType.setDisplayOrder(restaurantType.getDisplayOrder());
        }

        return restaurantTypeRepository.saveAndFlush(currentRestaurantType);
    }

    private static void validateSlug(String slug) {
        if (slug == null || slug.isBlank() || slug.length() > 255)
            throw new IllegalArgumentException("Slug must contain 1 to 255 characters");
    }

    public ResultPaginationDTO getAllRestaurantTypes(
            Specification<RestaurantType> spec, Pageable pageable) {
        Page<RestaurantType> page = this.restaurantTypeRepository.findAll(spec, pageable);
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
    public void deleteRestaurantType(Long id) {
        CatalogAccess.admin();
        Optional<RestaurantType> restaurantTypeOpt = this.restaurantTypeRepository.findById(id);
        RestaurantType restaurantType = restaurantTypeOpt.get();
        restaurantType
                .getRestaurants()
                .forEach(
                        restaurant -> {
                            restaurant.getRestaurantTypes().remove(restaurantType);
                        });
        this.restaurantTypeRepository.deleteById(id);
    }
}
