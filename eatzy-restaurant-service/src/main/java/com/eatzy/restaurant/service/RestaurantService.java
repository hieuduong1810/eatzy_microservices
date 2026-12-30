package com.eatzy.restaurant.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.common.service.MapboxService;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.restaurant.client.InteractionServiceClient;
import com.eatzy.restaurant.designpattern.strategy.commission.CommissionStrategy;
import com.eatzy.restaurant.designpattern.strategy.ranking.GuestRankingStrategy;
import com.eatzy.restaurant.designpattern.strategy.ranking.PersonalizedRankingStrategy;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.domain.RestaurantType;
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
    private final RankingRadius rankingRadius;
    private final RecentSearches recentSearches;
    private final DeliveredOrders deliveredOrders;
    private final com.eatzy.restaurant.ops.service.StoreViews storeViews;
    private final com.eatzy.restaurant.repository.RestaurantStaffRepository staff;
    private final com.eatzy.restaurant.repository.RestaurantTypeRepository types;
    /** The answers to an application, before the store has ever been open. */
    private static final java.util.Set<String> UNDECIDED = java.util.Set.of("PENDING", "REJECTED");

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
            DishRepository dishes,
            RankingRadius rankingRadius,
            RecentSearches recentSearches,
            DeliveredOrders deliveredOrders,
            com.eatzy.restaurant.ops.service.StoreViews storeViews,
            com.eatzy.restaurant.repository.RestaurantStaffRepository staff,
            com.eatzy.restaurant.repository.RestaurantTypeRepository types) {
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
        this.rankingRadius = rankingRadius;
        this.recentSearches = recentSearches;
        this.deliveredOrders = deliveredOrders;
        this.storeViews = storeViews;
        this.staff = staff;
        this.types = types;
    }

    // ==================== CRUD ====================

    public Restaurant getRestaurantById(Long id) {
        return restaurantRepository.findById(id).orElse(null);
    }

    /** Tao nha hang moi. Su dung Builder Pattern (#1) de tao DTO tra ve. */
    public ResRestaurantDTO createRestaurant(Restaurant restaurant) throws IdInvalidException {
        CatalogAccess.createId(restaurant.getId());
        if (!CatalogAccess.isAdmin()) {
            if (!CatalogAccess.hasRole("RESTAURANT"))
                throw new org.springframework.security.access.AccessDeniedException(
                        "Restaurant role required");
            restaurant.setOwnerId(CatalogAccess.actorId());
            restaurant.setStatus("PENDING");
            restaurant.setCommissionRate(null);
            restaurant.setSlug(null);
            StoreApplication.check(restaurant);
            if (restaurant.getAvatarUrl() != null)
                restaurant.setAvatarUrl(pictureAddress(restaurant.getAvatarUrl()));
            if (restaurant.getCoverImageUrl() != null)
                restaurant.setCoverImageUrl(pictureAddress(restaurant.getCoverImageUrl()));
        }
        restaurant.setRejectionReason(null);
        restaurant.setAverageRating(BigDecimal.ZERO);
        restaurant.setOneStarCount(0);
        restaurant.setTwoStarCount(0);
        restaurant.setThreeStarCount(0);
        restaurant.setFourStarCount(0);
        restaurant.setFiveStarCount(0);
        if (restaurant.getOwnerId() == null) throw new IdInvalidException("Owner is required");
        if (restaurantRepository.findByOwnerId(restaurant.getOwnerId()).isPresent())
            throw new IdInvalidException("Owner already has a restaurant");
        if (staff.existsByUserId(restaurant.getOwnerId()))
            throw new IdInvalidException("This account works for another store");
        if (restaurantRepository.existsByName(restaurant.getName())) {
            throw new IdInvalidException("Restaurant name already exists: " + restaurant.getName());
        }
        giveSlug(restaurant);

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

        CatalogAccess.require(current, StoreRight.MANAGE_STORE);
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
            current.setRejectionReason(null);
        }
        if (restaurant.getSchedule() != null) current.setSchedule(restaurant.getSchedule());
        if (restaurant.getAvatarUrl() != null)
            current.setAvatarUrl(pictureAddress(restaurant.getAvatarUrl()));
        if (restaurant.getCoverImageUrl() != null)
            current.setCoverImageUrl(pictureAddress(restaurant.getCoverImageUrl()));
        // Its owner says it once, with the application: it decides in which lists customers find the store
        if (restaurant.getRestaurantTypes() != null && CatalogAccess.isAdmin())
            current.setRestaurantTypes(knownTypes(restaurant.getRestaurantTypes()));
        if ("REJECTED".equals(current.getStatus()) && !CatalogAccess.isAdmin()) {
            // What the administrator asked for was put right: it is looked at again
            if (restaurant.getRestaurantTypes() != null)
                current.setRestaurantTypes(restaurant.getRestaurantTypes());
            StoreApplication.check(current);
            current.setStatus("PENDING");
            current.setRejectionReason(null);
        }
        giveSlug(current);

        Restaurant saved = restaurantRepository.save(current);
        return restaurantMapper.convertToDTO(saved);
    }

    /** Only their ids are taken from the request. An empty list leaves the store without any. */
    private List<RestaurantType> knownTypes(List<RestaurantType> wanted) throws IdInvalidException {
        List<Long> ids = wanted.stream().map(RestaurantType::getId).distinct().toList();
        if (ids.isEmpty()) return new ArrayList<>();
        List<RestaurantType> found = ids.contains(null) ? List.of() : types.findByIdIn(ids);
        if (found.size() != ids.size()) throw new IdInvalidException("Restaurant type not found");
        return new ArrayList<>(found);
    }

    private void giveSlug(Restaurant restaurant) {
        if (restaurant.getSlug() == null || restaurant.getSlug().isBlank())
            restaurant.setSlug(StoreSlug.of(restaurant.getName(), restaurantRepository::existsBySlug));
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

    public ResRestaurantDTO getMyRestaurant(Long userId) {
        return restaurantRepository
                .findByMember(userId)
                .map(
                        restaurant -> {
                            ResRestaurantDTO mine = restaurantMapper.convertToDTO(restaurant);
                            if (mine != null) mine.setRejectionReason(restaurant.getRejectionReason());
                            return mine;
                        })
                .orElse(null);
    }

    /** The store somebody owns or works for. */
    public Restaurant getRestaurantOf(Long userId) {
        return restaurantRepository.findByMember(userId).orElse(null);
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

        requireUndecided(restaurant);

        restaurant.setStatus("APPROVED");
        restaurant.setRejectionReason(null);
        giveSlug(restaurant);
        Restaurant saved = restaurantRepository.save(restaurant);
        log.info("✅ Restaurant approved: {} (ID: {})", saved.getName(), saved.getId());

        // Publish Kafka event -> communication-service will handle email + WebSocket
        restaurantEventProducer.publishRestaurantApproved(saved);

        return restaurantMapper.convertToDTO(saved);
    }

    /** Refuses the store somebody applied with. The owner hears why, and can apply again. */
    @org.springframework.transaction.annotation.Transactional
    public ResRestaurantDTO rejectRestaurant(Long id, String reason) throws IdInvalidException {
        CatalogAccess.admin();
        Restaurant restaurant = getRestaurantById(id);
        if (restaurant == null) throw new IdInvalidException("Restaurant not found with id: " + id);
        requireUndecided(restaurant);
        String text = reason == null ? "" : reason.strip();
        if (text.isEmpty() || text.length() > 500)
            throw new IdInvalidException("Say in up to 500 characters why the store is refused");

        restaurant.setStatus("REJECTED");
        restaurant.setRejectionReason(text);
        Restaurant saved = restaurantRepository.save(restaurant);
        restaurantEventProducer.publishRestaurantRejected(saved);
        return restaurantMapper.convertToDTO(saved);
    }

    private static void requireUndecided(Restaurant restaurant) throws IdInvalidException {
        if (!UNDECIDED.contains(java.util.Objects.toString(restaurant.getStatus(), "")))
            throw new IdInvalidException("This store was already approved");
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

        // 0. Tim theo ten nha hang, mon an hoac danh muc
        SearchKeyword search = SearchKeyword.of(keyword);
        Specification<Restaurant> finalSpec = spec;
        if (search != null)
            finalSpec = finalSpec != null ? finalSpec.and(search.matches()) : search.matches();

        if (lat == null
                || lng == null
                || lat.abs().compareTo(new BigDecimal("90")) > 0
                || lng.abs().compareTo(new BigDecimal("180")) > 0)
            throw new IllegalArgumentException("A valid latitude and longitude are required");
        if (pageable.getPageSize() > 100 || pageable.getOffset() > Integer.MAX_VALUE - 100)
            throw new IllegalArgumentException("Requested page exceeds the supported limit");
        double radiusKm = rankingRadius.km().doubleValue();
        double latDelta = radiusKm / 111.0;
        double lngDelta =
                radiusKm / (111.0 * Math.max(0.01, Math.cos(Math.toRadians(lat.doubleValue()))));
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

        // 2.1. Neu user co truyen param sort (vi du: sort=averageRating,desc): xep toan bo roi moi chia trang
        fillSortValues(rankedList, search);
        java.util.Comparator<ResRestaurantMagazineDTO> wanted = null;
        for (org.springframework.data.domain.Sort.Order order : pageable.getSort()) {
            var next =
                    switch (order.getProperty()) {
                        case "distance" -> by(order, ResRestaurantMagazineDTO::getDistance);
                        case "averageRating" -> by(order, ResRestaurantMagazineDTO::getAverageRating);
                        case "finalScore" -> by(order, ResRestaurantMagazineDTO::getFinalScore);
                        case "lowestPrice" -> by(order, ResRestaurantMagazineDTO::getLowestPrice);
                        case "totalOrders" -> by(order, ResRestaurantMagazineDTO::getTotalOrders);
                        case "name" -> by(
                                order,
                                (ResRestaurantMagazineDTO r) ->
                                        r.getName() == null ? null : r.getName().toLowerCase(java.util.Locale.ROOT));
                        default -> null;
                    };
            if (next != null) wanted = wanted == null ? next : wanted.thenComparing(next);
        }
        // The sort is stable: equal restaurants keep the order of the ranking
        if (wanted != null) rankedList.sort(wanted);

        // 3. SubList Pagination trong Memory
        int start = (int) pageable.getOffset();
        int end = Math.min((start + pageable.getPageSize()), rankedList.size());

        List<ResRestaurantMagazineDTO> pagedList = new ArrayList<>();
        if (start < rankedList.size()) {
            pagedList = rankedList.subList(start, end);
        }

        if (!pagedList.isEmpty()) fillMagazineDishes(pagedList, search);
        recentSearches.remember(userId, search, pagedList);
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

    /** Restaurants without a value come last, whichever way it is sorted. */
    private static <T extends Comparable<? super T>> java.util.Comparator<ResRestaurantMagazineDTO> by(
            org.springframework.data.domain.Sort.Order order,
            java.util.function.Function<ResRestaurantMagazineDTO, T> value) {
        java.util.Comparator<T> direction =
                order.isDescending()
                        ? java.util.Comparator.reverseOrder()
                        : java.util.Comparator.naturalOrder();
        return java.util.Comparator.comparing(value, java.util.Comparator.nullsLast(direction));
    }

    private void fillSortValues(List<ResRestaurantMagazineDTO> restaurants, SearchKeyword search) {
        if (restaurants.isEmpty()) return;
        Map<Long, Long> delivered = deliveredOrders.byRestaurant();
        var lowest =
                dishes.lowestPrices(
                                restaurants.stream().map(ResRestaurantMagazineDTO::getId).toList(),
                                search == null ? "%" : search.loose(),
                                search == null ? "%" : search.exact())
                        .stream()
                        .collect(
                                Collectors.toMap(
                                        DishRepository.LowestPrice::getRestaurantId,
                                        DishRepository.LowestPrice::getPrice));
        for (var restaurant : restaurants) {
            restaurant.setLowestPrice(lowest.get(restaurant.getId()));
            if (delivered != null)
                restaurant.setTotalOrders(delivered.getOrDefault(restaurant.getId(), 0L));
        }
    }

    private void fillMagazineDishes(List<ResRestaurantMagazineDTO> page, SearchKeyword search) {
        var ids = page.stream().map(ResRestaurantMagazineDTO::getId).toList();
        var byRestaurant = dishes.magazineDishes(ids, search == null ? "%" : search.loose(), search == null ? "%" : search.exact()).stream()
                .collect(Collectors.groupingBy(DishRepository.MagazineDish::getRestaurantId));
        for (var restaurant : page) {
            var categories = new LinkedHashMap<Long, ResRestaurantMagazineDTO.Category>();
            for (var dish : byRestaurant.getOrDefault(restaurant.getId(), List.of())) {
                var category = categories.computeIfAbsent(dish.getCategoryId(), id ->
                        new ResRestaurantMagazineDTO.Category(id,
                                dish.getCategoryName() == null ? "Other dishes" : dish.getCategoryName(),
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

        countView(restaurant);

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
                String searchClick = recentSearches.clicked(userId, restaurant.getId());
                if (searchClick != null)
                    restaurantEventProducer.publishSearchEvent(
                            searchClick, userId, restaurant.getId(), typeIds);
            }
        } catch (Exception e) {
            log.trace("Could not track view event (maybe unauthenticated)");
        }

        return restaurantMapper.convertToDTO(restaurant);
    }

    /** Customers and visitors only: an owner who looks at their own page is no demand. */
    private void countView(Restaurant restaurant) {
        if (List.of("RESTAURANT", "ADMIN", "DRIVER").stream().anyMatch(CatalogAccess::hasRole)) return;
        Long customer = null;
        try {
            customer = SecurityUtils.getCurrentUserId();
        } catch (Exception visitor) {
            log.trace("Store page opened without an account");
        }
        storeViews.opened(restaurant, customer);
    }

    public void openCurrentRestaurant(Long ownerId) throws IdInvalidException {
        Restaurant restaurant =
                restaurantRepository
                        .findByMember(ownerId)
                        .orElseThrow(
                                () ->
                                        new IdInvalidException(
                                                "Owner does not have a restaurant: " + ownerId));
        CatalogAccess.require(restaurant, StoreRight.MANAGE_STORE);
        if (!java.util.Set.of("APPROVED", "ACTIVE", "OPEN", "CLOSED")
                .contains(java.util.Objects.toString(restaurant.getStatus(), "")))
            throw new IdInvalidException("Restaurant must be approved before opening");
        restaurant.setStatus("OPEN");
        restaurantRepository.save(restaurant);
    }

    public void closeCurrentRestaurant(Long ownerId) throws IdInvalidException {
        Restaurant restaurant =
                restaurantRepository
                        .findByMember(ownerId)
                        .orElseThrow(
                                () ->
                                        new IdInvalidException(
                                                "Owner does not have a restaurant: " + ownerId));
        CatalogAccess.require(restaurant, StoreRight.MANAGE_STORE);
        if (!java.util.Set.of("APPROVED", "ACTIVE", "OPEN", "CLOSED")
                .contains(java.util.Objects.toString(restaurant.getStatus(), "")))
            throw new IdInvalidException("Restaurant has not been approved");
        restaurant.setStatus("CLOSED");
        restaurantRepository.save(restaurant);
    }

    // ==================== HELPER ====================

}
