package com.eatzy.restaurant.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.service.MapboxService;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.restaurant.client.InteractionServiceClient;
import com.eatzy.restaurant.designpattern.strategy.commission.CommissionStrategy;
import com.eatzy.restaurant.designpattern.strategy.ranking.GuestRankingStrategy;
import com.eatzy.restaurant.designpattern.strategy.ranking.PersonalizedRankingStrategy;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.dto.res.ResRestaurantDTO;
import com.eatzy.restaurant.dto.res.ResRestaurantMagazineDTO;
import com.eatzy.restaurant.kafka.RestaurantEventProducer;
import com.eatzy.restaurant.mapper.RestaurantMapper;
import com.eatzy.restaurant.repository.DishRepository;
import com.eatzy.restaurant.repository.RestaurantRepository;

import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Slf4j
public class RestaurantService {

    private final RestaurantRepository restaurantRepository;
    private final MapboxService mapboxService;
    private final Map<String, CommissionStrategy> strategyMap; // Strategy Pattern
    private final RestaurantMapper restaurantMapper;
    private final GuestRankingStrategy guestRankingStrategy;
    private final PersonalizedRankingStrategy personalizedRankingStrategy;
    private final InteractionServiceClient interactionServiceClient;
    private final RestaurantEventProducer restaurantEventProducer;
    private final NearbyCandidateReader nearbyCandidates;
    private final DishRepository dishes;

    public RestaurantService(
            RestaurantRepository restaurantRepository,
            MapboxService mapboxService,
            Map<String, CommissionStrategy> strategyMap,
            RestaurantMapper restaurantMapper,
            GuestRankingStrategy guestRankingStrategy,
            PersonalizedRankingStrategy personalizedRankingStrategy,
            InteractionServiceClient interactionServiceClient,
            RestaurantEventProducer restaurantEventProducer,
            NearbyCandidateReader nearbyCandidates,
            DishRepository dishes) {
        this.restaurantRepository = restaurantRepository;
        this.mapboxService = mapboxService;
        this.strategyMap = strategyMap;
        this.restaurantMapper = restaurantMapper;
        this.guestRankingStrategy = guestRankingStrategy;
        this.personalizedRankingStrategy = personalizedRankingStrategy;
        this.interactionServiceClient = interactionServiceClient;
        this.restaurantEventProducer = restaurantEventProducer;
        this.nearbyCandidates = nearbyCandidates;
        this.dishes = dishes;
    }

    // ==================== CRUD ====================

    public Restaurant getRestaurantById(Long id) {
        return restaurantRepository.findById(id).orElse(null);
    }

    /** Tao nha hang moi. Su dung Builder Pattern (#1) de tao DTO tra ve. */
    public ResRestaurantDTO createRestaurant(Restaurant restaurant) throws IdInvalidException {
        CatalogAccess.createId(restaurant.getId());
        if (!CatalogAccess.hasRole("ADMIN")) {
            if (!CatalogAccess.hasRole("RESTAURANT"))
                throw new org.springframework.security.access.AccessDeniedException(
                        "Restaurant role required");
            restaurant.setOwnerId(CatalogAccess.actorId());
            restaurant.setStatus("PENDING");
            restaurant.setCommissionRate(null);
        }
        restaurant.setAverageRating(BigDecimal.ZERO);
        restaurant.setOneStarCount(0);
        restaurant.setTwoStarCount(0);
        restaurant.setThreeStarCount(0);
        restaurant.setFourStarCount(0);
        restaurant.setFiveStarCount(0);
        if (restaurant.getOwnerId() == null) throw new IdInvalidException("Owner is required");
        if (restaurantRepository.findByOwnerId(restaurant.getOwnerId()).isPresent())
            throw new IdInvalidException("Owner already has a restaurant");
        if (restaurantRepository.existsByName(restaurant.getName())) {
            throw new IdInvalidException("Restaurant name already exists: " + restaurant.getName());
        }

        Restaurant saved = restaurantRepository.save(restaurant);
        log.info("✅ Created restaurant: {} (ID: {})", saved.getName(), saved.getId());

        // ★ BUILDER PATTERN (#1): Tao DTO bang Builder thay vi setter loi nhoi
        return ResRestaurantDTO.builder()
                .id(saved.getId())
                .ownerId(saved.getOwnerId())
                .name(saved.getName())
                .slug(saved.getSlug())
                .address(saved.getAddress())
                .description(saved.getDescription())
                .latitude(saved.getLatitude())
                .longitude(saved.getLongitude())
                .contactPhone(saved.getContactPhone())
                .status(saved.getStatus())
                .commissionRate(saved.getCommissionRate())
                .averageRating(saved.getAverageRating())
                .schedule(saved.getSchedule())
                .avatarUrl(saved.getAvatarUrl())
                .coverImageUrl(saved.getCoverImageUrl())
                .build();
    }

    public ResRestaurantDTO updateRestaurant(Restaurant restaurant) throws IdInvalidException {
        Restaurant current = getRestaurantById(restaurant.getId());
        if (current == null) {
            throw new IdInvalidException("Restaurant not found with id: " + restaurant.getId());
        }

        CatalogAccess.owner(current);
        if (restaurant.getName() != null) current.setName(restaurant.getName());
        if (restaurant.getAddress() != null) current.setAddress(restaurant.getAddress());
        if (restaurant.getDescription() != null)
            current.setDescription(restaurant.getDescription());
        if (restaurant.getLatitude() != null) current.setLatitude(restaurant.getLatitude());
        if (restaurant.getLongitude() != null) current.setLongitude(restaurant.getLongitude());
        if (restaurant.getContactPhone() != null)
            current.setContactPhone(restaurant.getContactPhone());
        if (restaurant.getStatus() != null && !restaurant.getStatus().equals(current.getStatus())) {
            CatalogAccess.admin();
            current.setStatus(restaurant.getStatus());
        }
        if (restaurant.getSchedule() != null) current.setSchedule(restaurant.getSchedule());
        if (restaurant.getAvatarUrl() != null)
            current.setAvatarUrl(pictureAddress(restaurant.getAvatarUrl()));
        if (restaurant.getCoverImageUrl() != null)
            current.setCoverImageUrl(pictureAddress(restaurant.getCoverImageUrl()));

        Restaurant saved = restaurantRepository.save(current);
        return restaurantMapper.convertToDTO(saved);
    }

    /** A web address that fits the column; an empty one takes the picture away. */
    private static String pictureAddress(String address) throws IdInvalidException {
        String value = address.strip();
        if (value.isEmpty()) return null;
        if (value.length() > 255 || !value.matches("https?://\\S+"))
            throw new IdInvalidException("Picture address is not valid");
        return value;
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public ResultPaginationDTO getAllRestaurants(
            Specification<Restaurant> spec, Pageable pageable) {
        Page<Restaurant> page = restaurantRepository.findAll(spec, pageable);
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal(page.getTotalElements());
        meta.setPages(page.getTotalPages());
        result.setMeta(meta);
        result.setResult(
                page.getContent().stream()
                        .map(restaurantMapper::convertToDTO)
                        .collect(Collectors.toList()));
        return result;
    }

    public void deleteRestaurant(Long id) {
        CatalogAccess.owner(getRestaurantById(id));
        restaurantRepository.deleteById(id);
    }

    public ResRestaurantDTO getCurrentOwnerRestaurant(Long ownerId) {
        return restaurantRepository
                .findByOwnerId(ownerId)
                .map(restaurantMapper::convertToDTO)
                .orElse(null);
    }

    public Restaurant getRestaurantByOwnerId(Long ownerId) {
        return restaurantRepository.findByOwnerId(ownerId).orElse(null);
    }

    // ==================== DESIGN PATTERN ENDPOINTS ====================

    /**
     * Duyet nha hang - phat Kafka event de communication-service gui email + WebSocket. Thay the
     * Spring local Observer Pattern bang Distributed Observer (Kafka). restaurant-service khong can
     * biet communication-service ton tai.
     */
    @org.springframework.transaction.annotation.Transactional
    public ResRestaurantDTO approveRestaurant(Long id) throws IdInvalidException {
        CatalogAccess.admin();
        Restaurant restaurant = getRestaurantById(id);
        if (restaurant == null) {
            throw new IdInvalidException("Restaurant not found with id: " + id);
        }

        restaurant.setStatus("APPROVED");
        Restaurant saved = restaurantRepository.save(restaurant);
        log.info("✅ Restaurant approved: {} (ID: {})", saved.getName(), saved.getId());

        // Publish Kafka event -> communication-service will handle email + WebSocket
        restaurantEventProducer.publishRestaurantApproved(saved);

        return restaurantMapper.convertToDTO(saved);
    }

    /**
     * ★ STRATEGY PATTERN (#4): Tinh hoa hong dua tren loai nha hang.
     *
     * @param restaurantId ID cua nha hang
     * @param revenue Tong doanh thu
     * @param tier Hang muc: "standardCommission", "premiumCommission", "freeTrialCommission"
     */
    public BigDecimal calculateCommission(Long restaurantId, BigDecimal revenue, String tier)
            throws IdInvalidException {
        Restaurant restaurant = getRestaurantById(restaurantId);
        if (restaurant == null) {
            throw new IdInvalidException("Restaurant not found with id: " + restaurantId);
        }

        CommissionStrategy strategy = strategyMap.get(tier);
        if (strategy == null) {
            throw new IdInvalidException(
                    "Unknown commission tier: " + tier + ". Available: " + strategyMap.keySet());
        }

        BigDecimal commission = strategy.calculateCommission(revenue);
        log.info(
                "💰 [STRATEGY: {}] Restaurant: {} | Revenue: {} | Commission: {}",
                strategy.getStrategyName(),
                restaurant.getName(),
                revenue,
                commission);
        return commission;
    }

    /** ★ ADAPTER PATTERN (#5): Tinh khoang cach tu nguoi dung toi nha hang. */
    public BigDecimal calculateDistanceToRestaurant(
            Long restaurantId, BigDecimal userLat, BigDecimal userLng) throws IdInvalidException {
        Restaurant restaurant = getRestaurantById(restaurantId);
        if (restaurant == null) {
            throw new IdInvalidException("Restaurant not found with id: " + restaurantId);
        }
        if (restaurant.getLatitude() == null || restaurant.getLongitude() == null) {
            throw new IdInvalidException("Restaurant does not have location data");
        }

        // Service truc tiep goi mapboxService tu common
        return mapboxService.getDrivingDistance(
                userLat, userLng, restaurant.getLatitude(), restaurant.getLongitude());
    }

    public ResultPaginationDTO getNearbyRestaurants(
            BigDecimal lat,
            BigDecimal lng,
            String keyword,
            Specification<Restaurant> spec,
            Pageable pageable) {

        // 0. Xay dung Specification cho keyword (tim kiem theo ten nha hang, mon an hoac danh muc)
        Specification<Restaurant> finalSpec = spec;
        if (keyword != null && !keyword.trim().isEmpty()) {
            String searchKeyword = "%" + keyword.trim().toLowerCase() + "%";
            Specification<Restaurant> searchSpec =
                    (root, query, criteriaBuilder) -> {
                        var namePredicate =
                                criteriaBuilder.like(
                                        criteriaBuilder.lower(root.get("name")), searchKeyword);

                        var dishSubquery = query.subquery(Long.class);
                        var dishRoot = dishSubquery.from(Restaurant.class);
                        var dishCategoryJoin = dishRoot.join("dishCategories");
                        var dishJoin = dishCategoryJoin.join("dishes");
                        dishSubquery
                                .select(dishRoot.get("id"))
                                .where(
                                        criteriaBuilder.and(
                                                criteriaBuilder.equal(
                                                        dishRoot.get("id"), root.get("id")),
                                                criteriaBuilder.like(
                                                        criteriaBuilder.lower(dishJoin.get("name")),
                                                        searchKeyword)));
                        var dishPredicate = criteriaBuilder.exists(dishSubquery);

                        var categorySubquery = query.subquery(Long.class);
                        var categoryRoot = categorySubquery.from(Restaurant.class);
                        var categoryJoin = categoryRoot.join("dishCategories");
                        categorySubquery
                                .select(categoryRoot.get("id"))
                                .where(
                                        criteriaBuilder.and(
                                                criteriaBuilder.equal(
                                                        categoryRoot.get("id"), root.get("id")),
                                                criteriaBuilder.like(
                                                        criteriaBuilder.lower(
                                                                categoryJoin.get("name")),
                                                        searchKeyword)));
                        var categoryPredicate = criteriaBuilder.exists(categorySubquery);

                        return criteriaBuilder.or(namePredicate, dishPredicate, categoryPredicate);
                    };
            finalSpec = finalSpec != null ? finalSpec.and(searchSpec) : searchSpec;
        }

        if (lat == null
                || lng == null
                || lat.abs().compareTo(new BigDecimal("90")) > 0
                || lng.abs().compareTo(new BigDecimal("180")) > 0)
            throw new IllegalArgumentException("A valid latitude and longitude are required");
        if (pageable.getPageSize() > 100 || pageable.getOffset() > Integer.MAX_VALUE - 100)
            throw new IllegalArgumentException("Requested page exceeds the supported limit");
        double latDelta = 10.0 / 111.0;
        double lngDelta =
                10.0 / (111.0 * Math.max(0.01, Math.cos(Math.toRadians(lat.doubleValue()))));
        Specification<Restaurant> nearby =
                (r, q, cb) ->
                        cb.and(
                                r.get("status").in("ACTIVE", "OPEN"),
                                cb.between(
                                        r.get("latitude"),
                                        lat.subtract(BigDecimal.valueOf(latDelta)),
                                        lat.add(BigDecimal.valueOf(latDelta))),
                                cb.between(
                                        r.get("longitude"),
                                        lng.subtract(BigDecimal.valueOf(lngDelta)),
                                        lng.add(BigDecimal.valueOf(lngDelta))));
        finalSpec = finalSpec == null ? nearby : finalSpec.and(nearby);
        List<Restaurant> restaurants = nearbyCandidates.read(finalSpec);

        // 1. Get current userId
        Long userId = null;
        try {
            userId = SecurityUtils.getCurrentUserId();
        } catch (Exception e) {
            log.trace("User unauthenticated for nearby restaurants search");
        }

        // Searching does not imply that the user clicked every matching restaurant.

        // 2. Ap dung Design Pattern: Strategy Pattern cho Ranking mac dinh
        List<ResRestaurantMagazineDTO> rankedList;
        if (userId != null) {
            rankedList =
                    personalizedRankingStrategy.calculateAndSort(restaurants, lat, lng, userId);
        } else {
            rankedList = guestRankingStrategy.calculateAndSort(restaurants, lat, lng, null);
        }

        // 2.1. Neu user co truyen param sort (vi du: sort=averageRating,desc), ta se de de sap xep
        if (pageable.getSort().isSorted()) {
            java.util.Comparator<ResRestaurantMagazineDTO> customComparator = null;
            for (org.springframework.data.domain.Sort.Order order : pageable.getSort()) {
                java.util.Comparator<ResRestaurantMagazineDTO> propertyComparator = null;
                switch (order.getProperty()) {
                    case "distance":
                        propertyComparator =
                                java.util.Comparator.comparing(
                                        ResRestaurantMagazineDTO::getDistance,
                                        java.util.Comparator.nullsLast(
                                                java.util.Comparator.naturalOrder()));
                        break;
                    case "averageRating":
                        propertyComparator =
                                java.util.Comparator.comparing(
                                        ResRestaurantMagazineDTO::getAverageRating,
                                        java.util.Comparator.nullsLast(
                                                java.util.Comparator.naturalOrder()));
                        break;
                    case "finalScore":
                        propertyComparator =
                                java.util.Comparator.comparing(
                                        ResRestaurantMagazineDTO::getFinalScore,
                                        java.util.Comparator.nullsFirst(
                                                java.util.Comparator.naturalOrder()));
                        break;
                    case "name":
                        propertyComparator =
                                java.util.Comparator.comparing(
                                        ResRestaurantMagazineDTO::getName,
                                        String.CASE_INSENSITIVE_ORDER);
                        break;
                }

                if (propertyComparator != null) {
                    if (order.isDescending()) {
                        propertyComparator = propertyComparator.reversed();
                    }
                    if (customComparator == null) {
                        customComparator = propertyComparator;
                    } else {
                        customComparator = customComparator.thenComparing(propertyComparator);
                    }
                }
            }
            if (customComparator != null) {
                rankedList.sort(customComparator);
            }
        }

        // 3. SubList Pagination trong Memory
        int start = (int) pageable.getOffset();
        int end = Math.min((start + pageable.getPageSize()), rankedList.size());

        List<ResRestaurantMagazineDTO> pagedList = new ArrayList<>();
        if (start < rankedList.size()) {
            pagedList = rankedList.subList(start, end);
        }

        if (!pagedList.isEmpty()) fillMagazineDishes(pagedList, keyword);
        ResultPaginationDTO result = new ResultPaginationDTO();
        ResultPaginationDTO.Meta meta = new ResultPaginationDTO.Meta();
        meta.setPage(pageable.getPageNumber() + 1);
        meta.setPageSize(pageable.getPageSize());
        meta.setTotal((long) rankedList.size());
        meta.setPages((int) Math.ceil((double) rankedList.size() / pageable.getPageSize()));
        result.setMeta(meta);
        result.setResult(pagedList);
        return result;
    }

    private void fillMagazineDishes(List<ResRestaurantMagazineDTO> page, String keyword) {
        var ids = page.stream().map(ResRestaurantMagazineDTO::getId).toList();
        var search = keyword == null ? "%" : "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
        var byRestaurant = dishes.magazineDishes(ids, search).stream()
                .collect(Collectors.groupingBy(DishRepository.MagazineDish::getRestaurantId));
        for (var restaurant : page) {
            var categories = new LinkedHashMap<Long, ResRestaurantMagazineDTO.Category>();
            for (var dish : byRestaurant.getOrDefault(restaurant.getId(), List.of())) {
                var category = categories.computeIfAbsent(dish.getCategoryId(), id ->
                        new ResRestaurantMagazineDTO.Category(id,
                                dish.getCategoryName() == null ? "Món khác" : dish.getCategoryName(),
                                new ArrayList<>()));
                category.getDishes().add(new ResRestaurantMagazineDTO.Category.Dish(
                        dish.getId(), dish.getName(), dish.getDescription(), dish.getPrice(), dish.getImageUrl()));
            }
            restaurant.setCategory(List.copyOf(categories.values()));
        }
    }

    public ResRestaurantDTO getRestaurantDTOBySlug(String slug) throws IdInvalidException {
        Restaurant restaurant =
                restaurantRepository
                        .findBySlug(slug)
                        .orElseThrow(
                                () ->
                                        new IdInvalidException(
                                                "Restaurant not found by slug: " + slug));

        // Track RESTAURANT_VIEWED event
        try {
            Long userId = SecurityUtils.getCurrentUserId();
            if (userId != null) {
                List<Long> typeIds =
                        restaurant.getRestaurantTypes().stream()
                                .map(t -> t.getId())
                                .collect(Collectors.toList());
                restaurantEventProducer.publishSearchEvent(
                        "RESTAURANT_VIEWED", userId, restaurant.getId(), typeIds);
            }
        } catch (Exception e) {
            log.trace("Could not track view event (maybe unauthenticated)");
        }

        return restaurantMapper.convertToDTO(restaurant);
    }

    public void openCurrentRestaurant(Long ownerId) throws IdInvalidException {
        Restaurant restaurant =
                restaurantRepository
                        .findByOwnerId(ownerId)
                        .orElseThrow(
                                () ->
                                        new IdInvalidException(
                                                "Owner does not have a restaurant: " + ownerId));
        CatalogAccess.owner(restaurant);
        if (!java.util.Set.of("APPROVED", "ACTIVE", "OPEN", "CLOSED")
                .contains(java.util.Objects.toString(restaurant.getStatus(), "")))
            throw new IdInvalidException("Restaurant must be approved before opening");
        restaurant.setStatus("OPEN");
        restaurantRepository.save(restaurant);
    }

    public void closeCurrentRestaurant(Long ownerId) throws IdInvalidException {
        Restaurant restaurant =
                restaurantRepository
                        .findByOwnerId(ownerId)
                        .orElseThrow(
                                () ->
                                        new IdInvalidException(
                                                "Owner does not have a restaurant: " + ownerId));
        CatalogAccess.owner(restaurant);
        if (!java.util.Set.of("APPROVED", "ACTIVE", "OPEN", "CLOSED")
                .contains(java.util.Objects.toString(restaurant.getStatus(), "")))
            throw new IdInvalidException("Restaurant has not been approved");
        restaurant.setStatus("CLOSED");
        restaurantRepository.save(restaurant);
    }

    // ==================== HELPER ====================

}
