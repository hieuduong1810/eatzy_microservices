package com.eatzy.order.service;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.event.OrderStatusChangedEvent;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.service.MapboxService;
import com.eatzy.common.service.RedisGeoService;
import com.eatzy.order.designpattern.adapter.AuthServiceClient;
import com.eatzy.order.designpattern.adapter.PaymentServiceClient;
import com.eatzy.order.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.order.designpattern.adapter.SystemConfigServiceClient;
import com.eatzy.order.designpattern.facade.OrderCreationFacade;
import com.eatzy.order.designpattern.template.DefaultDeliveryFeeCalculator;
import com.eatzy.order.domain.Order;
import com.eatzy.order.dto.request.ReqOrderDTO;
import com.eatzy.order.dto.response.ResDeliveryFeeDTO;
import com.eatzy.order.dto.response.ResOrderDTO;
import com.eatzy.order.kafka.OrderEventProducer;
import com.eatzy.order.mapper.OrderMapper;
import com.eatzy.order.repository.OrderRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

/**
 * Core Order Service - Uses: - State Pattern for status transitions - Strategy Pattern for delivery
 * fee calculation - Observer/Pub-Sub for publishing Kafka events - Adapter Pattern for calling
 * external services
 */
@Service
public class OrderService {

    @org.springframework.beans.factory.annotation.Autowired
    private OrderFulfillmentCommands fulfillment;

    @org.springframework.beans.factory.annotation.Autowired
    private OrderReadBatchReader readBatches;

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final OrderEventProducer orderEventProducer;
    private final DefaultDeliveryFeeCalculator deliveryFeeCalculator;
    private final MapboxService mapboxService;
    private final DynamicPricingService dynamicPricingService;
    private final AuthServiceClient authServiceClient;
    private final RestaurantServiceClient restaurantServiceClient;
    private final PaymentServiceClient paymentServiceClient;
    private final SystemConfigServiceClient systemConfigServiceClient;
    private final RedisGeoService redisGeoService;
    private final RedisRejectionService redisRejectionService;
    private final OrderEarningsSummaryService orderEarningsSummaryService;
    private final OrderCreationFacade orderCreationFacade;

    @org.springframework.beans.factory.annotation.Autowired private OrderSagaService saga;

    @org.springframework.beans.factory.annotation.Autowired
    private OrderSnapshotReader snapshotReader;

    @org.springframework.beans.factory.annotation.Autowired private OrderReportReader reportReader;

    @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager entityManager;

    public OrderService(
            OrderRepository orderRepository,
            OrderMapper orderMapper,
            OrderEventProducer orderEventProducer,
            DefaultDeliveryFeeCalculator deliveryFeeCalculator,
            MapboxService mapboxService,
            DynamicPricingService dynamicPricingService,
            AuthServiceClient authServiceClient,
            RestaurantServiceClient restaurantServiceClient,
            PaymentServiceClient paymentServiceClient,
            SystemConfigServiceClient systemConfigServiceClient,
            RedisRejectionService redisRejectionService,
            RedisGeoService redisGeoService,
            OrderEarningsSummaryService orderEarningsSummaryService,
            OrderCreationFacade orderCreationFacade) {
        this.orderRepository = orderRepository;
        this.orderMapper = orderMapper;
        this.orderEventProducer = orderEventProducer;
        this.deliveryFeeCalculator = deliveryFeeCalculator;
        this.mapboxService = mapboxService;
        this.dynamicPricingService = dynamicPricingService;
        this.authServiceClient = authServiceClient;
        this.restaurantServiceClient = restaurantServiceClient;
        this.paymentServiceClient = paymentServiceClient;
        this.systemConfigServiceClient = systemConfigServiceClient;
        this.redisRejectionService = redisRejectionService;
        this.redisGeoService = redisGeoService;
        this.orderEarningsSummaryService = orderEarningsSummaryService;
        this.orderCreationFacade = orderCreationFacade;
    }

    // ==================== QUERY METHODS ====================

    public Order getOrderById(Long id) {
        return orderRepository.findById(id).orElse(null);
    }

    public ResOrderDTO getOrderDTOById(Long id) {
        return orderMapper.toBatchDTOs(readBatches.detail(id)).stream().findFirst().orElse(null);
    }

    private ResultPaginationDTO readPage(Specification<Order> scope, Pageable pageable) {
        var page = readBatches.page(scope, pageable);
        var result = new ResultPaginationDTO();
        var meta = new ResultPaginationDTO.Meta();
        meta.setPage(page.pageable().getPageNumber() + 1);
        meta.setPageSize(page.pageable().getPageSize());
        meta.setTotal(page.total());
        meta.setPages(page.pages());
        result.setMeta(meta);
        result.setResult(orderMapper.toBatchDTOs(page.batch()));
        return result;
    }

    private Specification<Order> scope(String field, Long id, Specification<Order> filter) {
        Specification<Order> ownership = (root, query, cb) -> cb.equal(root.get(field), id);
        return filter == null ? ownership : ownership.and(filter);
    }

    public ResultPaginationDTO getAllOrdersDTO(Specification<Order> spec, Pageable p) {
        return readPage(spec, p);
    }

    public ResultPaginationDTO getOrdersDTOByRestaurantIdWithSpec(
            Long id, Specification<Order> filter, Pageable p) {
        return readPage(scope("restaurantId", id, filter), p);
    }

    public ResultPaginationDTO getOrdersDTOByCustomerIdWithSpec(
            Long id, Specification<Order> filter, Pageable p) {
        return readPage(scope("customerId", id, filter), p);
    }

    public ResultPaginationDTO getOrdersDTOByDriverIdWithSpec(
            Long id, Specification<Order> filter, Pageable p) {
        return readPage(scope("driverId", id, filter), p);
    }

    public List<ResOrderDTO> getOrdersDTOByRestaurantId(Long id) {
        return orderMapper.toBatchDTOs(readBatches.list(scope("restaurantId", id, null)));
    }

    public List<ResOrderDTO> getOrdersDTOByCustomerId(Long id) {
        return orderMapper.toBatchDTOs(readBatches.list(scope("customerId", id, null)));
    }

    public List<ResOrderDTO> getOrdersDTOByDriverId(Long id) {
        return orderMapper.toBatchDTOs(readBatches.list(scope("driverId", id, null)));
    }

    public List<ResOrderDTO> getOrdersDTOByRestaurantIdAndDateRange(
            Long id, Instant start, Instant end) {
        return reportReader.read(id, start, end);
    }

    public ResOrderDTO getActiveOrderDTOByDriverId(Long id) {
        return orderMapper.toBatchDTOs(readBatches.active(id)).stream().findFirst().orElse(null);
    }

    public List<ResOrderDTO> getOrdersDTOByRestaurantIdAndStatus(Long id, String status) {
        Specification<Order> state = (root, query, cb) -> cb.equal(root.get("orderStatus"), status);
        return orderMapper.toBatchDTOs(readBatches.list(scope("restaurantId", id, state)));
    }

    public ResultPaginationDTO getOrdersByCurrentOwnerRestaurant(
            Specification<Order> spec, Pageable pageable) throws IdInvalidException {
        Map<String, Object> myRestaurant = restaurantServiceClient.getMyRestaurant();
        if (myRestaurant == null || !myRestaurant.containsKey("id")) {
            throw new IdInvalidException("Owner does not have a restaurant");
        }
        Long restaurantId = Long.valueOf(myRestaurant.get("id").toString());
        return getOrdersDTOByRestaurantIdWithSpec(restaurantId, spec, pageable);
    }

    public List<ResOrderDTO> getOrdersByCurrentOwnerRestaurantAndStatus(String status)
            throws IdInvalidException {
        Map<String, Object> myRestaurant = restaurantServiceClient.getMyRestaurant();
        if (myRestaurant == null || !myRestaurant.containsKey("id")) {
            throw new IdInvalidException("Owner does not have a restaurant");
        }
        Long restaurantId = Long.valueOf(myRestaurant.get("id").toString());
        return getOrdersDTOByRestaurantIdAndStatus(restaurantId, status);
    }

    public ResDeliveryFeeDTO getDeliveryFee(
            Long restaurantId, BigDecimal deliveryLatitude, BigDecimal deliveryLongitude)
            throws IdInvalidException {
        // Get restaurant info via Adapter
        Map<String, Object> restData = restaurantServiceClient.getRestaurantById(restaurantId);
        if (restData == null) {
            throw new IdInvalidException("Restaurant not found with id: " + restaurantId);
        }

        BigDecimal restLat = getBigDecimalValue(restData, "latitude");
        BigDecimal restLng = getBigDecimalValue(restData, "longitude");
        if (restLat == null || restLng == null) {
            throw new IdInvalidException(
                    "Restaurant location is required to calculate delivery fee");
        }

        // Fetch configs
        BigDecimal baseFee = getSystemConfigValue("DELIVERY_BASE_FEE");
        BigDecimal baseDistance = getSystemConfigValue("DELIVERY_BASE_DISTANCE");
        BigDecimal perKmFee = getSystemConfigValue("DELIVERY_PER_KM_FEE");
        BigDecimal minFee = getSystemConfigValue("DELIVERY_MIN_FEE");

        // Get distance via Mapbox
        BigDecimal distance =
                mapboxService.getDrivingDistance(
                        restLat, restLng, deliveryLatitude, deliveryLongitude);

        if (distance == null) {
            log.warn("Failed to get driving distance from Mapbox, using base fee");
            return new ResDeliveryFeeDTO(
                    baseFee, null, BigDecimal.ONE, baseFee, baseDistance, perKmFee);
        }

        // Get surge multiplier from dynamic pricing service
        BigDecimal surgeMultiplier = dynamicPricingService.getSurgeMultiplier(restLat, restLng);

        // Calculate delivery fee using Template Method
        BigDecimal deliveryFee =
                deliveryFeeCalculator.calculate(
                        distance, baseFee, baseDistance, perKmFee, surgeMultiplier, minFee);

        ResDeliveryFeeDTO response = new ResDeliveryFeeDTO();
        response.setDeliveryFee(deliveryFee.setScale(2, RoundingMode.HALF_UP));
        response.setDistance(distance.setScale(2, RoundingMode.HALF_UP));
        response.setSurgeMultiplier(surgeMultiplier.setScale(2, RoundingMode.HALF_UP));
        response.setBaseFee(baseFee);
        response.setBaseDistance(baseDistance);
        response.setPerKmFee(perKmFee);
        return response;
    }

    // ==================== CREATE ORDER (Facade-like orchestration)
    // ====================

    public ResOrderDTO createOrderFromReqDTO(
            ReqOrderDTO reqOrderDTO, String clientIp, String baseUrl) throws IdInvalidException {
        return orderCreationFacade.createOrder(reqOrderDTO, clientIp, baseUrl);
    }

    public ResOrderDTO createOrderFromReqDTO(
            ReqOrderDTO request, String ip, String baseUrl, String key) throws IdInvalidException {
        return orderCreationFacade.createOrder(request, ip, baseUrl, key);
    }

    // ==================== STATUS TRANSITION METHODS (State Pattern)
    // ====================

    /**
     * Restaurant accepts order → status becomes PREPARING → automatically assign driver. Matches
     * eatzy_backend: acceptOrderByRestaurant calls assignDriver after accepting.
     */
    public ResOrderDTO acceptOrderByRestaurant(Long orderId) throws IdInvalidException {
        requireNoCallerTransaction();
        fulfillment.accept(orderId);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    /**
     * Assign the closest available driver to an order using Redis GEO + SQL validation + Mapbox.
     * Matches eatzy_backend 3-step logic: 1. Find nearby drivers via Redis GEO (fast spatial
     * search) 2. Query SQL to validate business rules (COD limit, status) 3. Find closest driver
     * using Mapbox API for real driving distance 4. Set driver status to UNAVAILABLE
     */
    @Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResOrderDTO assignDriver(Long orderId) throws IdInvalidException {
        Order order = snapshotReader.read(orderId);
        OrderSagaService.requireActive(order);
        funded(order);
        if (!Set.of("PREPARING", "READY").contains(order.getOrderStatus())
                || order.getDriverId() != null)
            throw new IdInvalidException("Order is not waiting for a driver");
        Map<String, Object> restaurant =
                restaurantServiceClient.getRestaurantById(order.getRestaurantId());
        BigDecimal lat = getBigDecimalValue(restaurant, "latitude"),
                lng = getBigDecimalValue(restaurant, "longitude");
        if (lat == null || lng == null)
            throw new IdInvalidException("Restaurant location unavailable");
        var geo =
                redisGeoService.findNearbyDrivers(
                        lat,
                        lng,
                        getSystemConfigValue("DRIVER_SEARCH_RADIUS_KM").doubleValue(),
                        10);
        if (geo == null) throw new IdInvalidException("No nearby driver");
        var candidates = convertGeoResultsToDriverList(geo);
        List<Long> rejected = redisRejectionService.getRejectedDriverIds(orderId);
        List<Long> ids =
                candidates.stream()
                        .map(d -> getLongValue(d, "userId"))
                        .filter(Objects::nonNull)
                        .filter(id -> !rejected.contains(id))
                        .toList();
        ids =
                authServiceClient.validateDriversByIds(
                        ids,
                        "COD".equals(order.getPaymentMethod()) ? order.getTotalAmount() : null);
        ids =
                paymentServiceClient.validateDriverWalletBalances(
                        ids); // availability checks fail closed
        Long chosen = null;
        BigDecimal shortest = null;
        int checked = 0;
        for (var candidate : candidates) {
            Long id = getLongValue(candidate, "userId");
            if (!ids.contains(id)) continue;
            if (checked++ >= 5) break;
            BigDecimal distance =
                    mapboxService.getDrivingDistance(
                            getBigDecimalValue(candidate, "latitude"),
                            getBigDecimalValue(candidate, "longitude"),
                            lat,
                            lng);
            if (distance != null && (shortest == null || distance.compareTo(shortest) < 0)) {
                shortest = distance;
                chosen = id;
            }
        }
        if (chosen == null) throw new IdInvalidException("No eligible driver could be reserved");
        String key = saga.submit(orderId, "RESERVE_DRIVER", chosen, null);
        saga.run(key);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    /**
     * Restaurant rejects order. Matches eatzy_backend: includes refund logic for already-paid
     * orders (WALLET/VNPAY).
     */
    @Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResOrderDTO rejectOrderByRestaurant(Long orderId, String cancellationReason)
            throws IdInvalidException {
        String key = saga.submit(orderId, "CANCEL", null, cancellationReason);
        saga.run(key);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    /**
     * Customer cancels order. Matches eatzy_backend: includes refund logic for already-paid orders
     * (WALLET/VNPAY).
     */
    @Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResOrderDTO cancelOrder(Long orderId, String cancellationReason)
            throws IdInvalidException {
        String key = saga.submit(orderId, "CANCEL_CUSTOMER", null, cancellationReason);
        saga.run(key);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public boolean cancelExpiredOrder(Long orderId, OrderTimeout timeout, java.time.Instant cutoff, String reason) {
        String key = saga.submitExpiredCancellation(orderId, timeout, cutoff, reason);
        if (key == null) return false;
        saga.run(key);
        return true;
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public boolean acceptUnrespondedOrder(Long orderId, Long driverId, java.time.Instant cutoff) {
        String key = saga.submitUnrespondedAcceptance(orderId, driverId, cutoff);
        if (key == null) return false;
        saga.run(key);
        return true;
    }

    public ResOrderDTO markOrderAsReady(Long orderId) throws IdInvalidException {
        requireNoCallerTransaction();
        fulfillment.ready(orderId);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    /**
     * Driver accepts order (internal method used by both manual accept and auto-accept). Matches
     * eatzy_backend: internalAcceptOrderByDriver - If COD payment: call processCODPaymentOnDelivery
     * - Set status to DRIVER_ASSIGNED - Clear assignedAt
     */
    @Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResOrderDTO acceptOrderByDriver(Long orderId, Long driverId) throws IdInvalidException {
        String key = saga.submit(orderId, "ACCEPT_DRIVER", driverId, null);
        saga.run(key);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    /**
     * Driver rejects order → find replacement driver. Matches eatzy_backend: rejectOrderByDriver 1.
     * Set current driver to AVAILABLE 2. Save rejection to Redis 3. Find nearby drivers excluding
     * rejected ones 4. Use Mapbox to find closest driver 5. Assign new driver or set driver to null
     * if none found
     */
    @Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResOrderDTO rejectOrderByDriver(Long orderId, Long driverId) throws IdInvalidException {
        String key = saga.submit(orderId, "RELEASE_DRIVER", driverId, null);
        saga.run(key);
        redisRejectionService.addRejectedDriver(orderId, driverId);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    public ResOrderDTO markOrderAsPickedUp(Long orderId, Long driverId) throws IdInvalidException {
        requireNoCallerTransaction();
        fulfillment.pickUp(orderId, driverId);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    public ResOrderDTO markOrderAsArrived(Long orderId, Long driverId) throws IdInvalidException {
        requireNoCallerTransaction();
        fulfillment.arrive(orderId, driverId);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    @Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResOrderDTO markOrderAsDelivered(Long orderId, Long driverId) throws IdInvalidException {
        String key = saga.submit(orderId, "DELIVER", driverId, null);
        saga.run(key);
        return orderMapper.toResOrderDTO(snapshotReader.read(orderId));
    }

    public ResOrderDTO updateOrder(Order orderUpdate) throws IdInvalidException {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.METHOD_NOT_ALLOWED,
                "Use explicit order lifecycle commands; generic entity updates are disabled");
    }

    public void deleteOrder(Long id) {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.METHOD_NOT_ALLOWED,
                "Order and payment audit records cannot be deleted through this API");
    }

    // ==================== HELPER METHODS ====================

    /**
     * Process refund if order was already paid via WALLET or VNPAY. Matches eatzy_backend refund
     * logic in cancelOrder and rejectOrderByRestaurant.
     */
    private void requireNoCallerTransaction() {
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isActualTransactionActive())
            throw new IllegalStateException(
                    "Use OrderFulfillmentCommands for atomic SQL composition; enrich responses"
                        + " after commit");
    }

    private Order locked(Long id) throws IdInvalidException {
        return orderRepository
                .findForUpdate(id)
                .orElseThrow(() -> new IdInvalidException("Order not found"));
    }

    private void funded(Order order) throws IdInvalidException {
        if (!"COD".equals(order.getPaymentMethod()) && !"PAID".equals(order.getPaymentStatus()))
            throw new IdInvalidException("Confirmed payment is required before fulfillment");
    }

    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${eatzy.assignment.delay-ms:10000}")
    public void assignWaitingOrders() {
        var waiting =
                orderRepository.findByOrderStatusInAndDriverIdIsNullOrderByPreparingAtAsc(
                        List.of("PREPARING", "READY"),
                        org.springframework.data.domain.PageRequest.of(0, 20));
        for (var order : waiting)
            try {
                assignDriver(order.getId());
            } catch (Exception e) {
                log.debug("Driver assignment pending for order {}", order.getId());
            }
    }

    /** Ghi mốc thời gian và phát order_status_events_topic cho Eatzy Advisor (docs/ai-advisor/14, O1-O2). */
    private void publishStatusEvent(Order order, String previousStatus) {
        try {
            java.time.Instant now = java.time.Instant.now();
            String st = String.valueOf(order.getOrderStatus());
            switch (st) {
                case "PREPARING" -> { if (order.getAcceptedAt() == null) order.setAcceptedAt(now); }
                case "READY" -> { if (order.getReadyAt() == null) order.setReadyAt(now); }
                case "PICKED_UP" -> { if (order.getPickedUpAt() == null) order.setPickedUpAt(now); }
                case "REJECTED" -> { if (order.getRejectedAt() == null) order.setRejectedAt(now); }
                default -> { }
            }
            orderRepository.save(order);
            java.util.List<java.util.Map<String, Object>> items = new java.util.ArrayList<>();
            if (order.getOrderItems() != null) {
                for (com.eatzy.order.domain.OrderItem it : order.getOrderItems()) {
                    java.util.Map<String, Object> m = new java.util.HashMap<>();
                    m.put("dishId", it.getDishId());
                    m.put("qty", it.getQuantity());
                    m.put("priceAtPurchase", it.getPriceAtPurchase());
                    items.add(m);
                }
            }
            java.util.Map<String, Object> ev = new java.util.HashMap<>();
            ev.put("orderId", order.getId());
            ev.put("restaurantId", order.getRestaurantId());
            ev.put("customerId", order.getCustomerId());
            ev.put("status", st);
            ev.put("prevStatus", previousStatus);
            ev.put("ts", now.toString());
            ev.put("items", items);
            ev.put("subtotal", order.getSubtotal());
            ev.put("discountAmount", order.getDiscountAmount());
            ev.put("voucherIds", order.getVoucherIds());
            ev.put("cancellationReason", order.getCancellationReason());
            ev.put("cancelledBy", order.getCancelledBy());
            orderEventProducer.publishOrderStatusEvent(ev);
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(OrderService.class).warn("Không phát được order_status_event: {}", e.getMessage());
        }
    }

    private void publishStatusChanged(Order order, String previousStatus, String message) {
        publishStatusEvent(order, previousStatus);
        orderEventProducer.publishOrderStatusChanged(
                new OrderStatusChangedEvent(
                        order.getId(),
                        previousStatus,
                        order.getOrderStatus(),
                        order.getCustomerId(),
                        order.getRestaurantId(),
                        order.getDriverId(),
                        message));
    }

    private BigDecimal getBigDecimalValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) return null;
        if (value instanceof BigDecimal) return (BigDecimal) value;
        return new BigDecimal(value.toString());
    }

    private String getStringValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value != null ? value.toString() : null;
    }

    private Long getLongValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) return null;
        if (value instanceof Long) return (Long) value;
        if (value instanceof Number) return ((Number) value).longValue();
        return Long.parseLong(value.toString());
    }

    /**
     * Convert Redis GeoResults to a list of driver data maps. Each map contains: userId (Long),
     * latitude (BigDecimal), longitude (BigDecimal), distance (Double in km).
     */
    private List<Map<String, Object>> convertGeoResultsToDriverList(
            GeoResults<GeoLocation<Object>> geoResults) {
        List<Map<String, Object>> drivers = new ArrayList<>();
        for (GeoResult<GeoLocation<Object>> result : geoResults.getContent()) {
            GeoLocation<Object> location = result.getContent();
            String driverIdStr = location.getName().toString();

            Map<String, Object> driverMap = new HashMap<>();
            try {
                driverMap.put("userId", Long.parseLong(driverIdStr));
            } catch (NumberFormatException e) {
                log.warn("Invalid driver ID in Redis GEO: {}", driverIdStr);
                continue;
            }

            // GeoLocation point: x = longitude, y = latitude
            if (location.getPoint() != null) {
                driverMap.put("latitude", BigDecimal.valueOf(location.getPoint().getY()));
                driverMap.put("longitude", BigDecimal.valueOf(location.getPoint().getX()));
            }

            // Distance in km
            if (result.getDistance() != null) {
                driverMap.put("distance", result.getDistance().getValue());
            }

            drivers.add(driverMap);
        }
        return drivers;
    }

    private BigDecimal getSystemConfigValue(String key) {
        return com.eatzy.order.service.RequiredOrderConfiguration.read(
                systemConfigServiceClient, key);
    }

    public boolean findAndAssignNextOrderForSpecificDriver(
            Long driverId, BigDecimal currentLat, BigDecimal currentLng) {
        assignWaitingOrders();
        return getActiveOrderDTOByDriverId(driverId) != null;
    }
}
