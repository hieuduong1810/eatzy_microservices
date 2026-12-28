package com.eatzy.order.mapper;

import com.eatzy.common.dto.*;
import com.eatzy.common.service.RedisGeoService;
import com.eatzy.order.designpattern.adapter.*;
import com.eatzy.order.domain.*;
import com.eatzy.order.dto.response.*;
import com.eatzy.order.repository.OrderEarningsSummaryRepository;
import com.eatzy.order.service.*;

import org.springframework.stereotype.Component;

import java.math.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Function;

/** Bounded request-local display enrichment. Purchase amounts are never recomputed. */
@Component
public class OrderMapper {
    private final AuthServiceClient auth;
    private final RestaurantServiceClient restaurants;
    private final PaymentServiceClient payment;
    private final OrderEarningsSummaryRepository earnings;
    private final RedisGeoService geo;
    private final OrderEnrichmentExecutor display;

    private final com.eatzy.order.service.OrderTimeouts timeouts;

    public OrderMapper(
            AuthServiceClient auth,
            RestaurantServiceClient restaurants,
            PaymentServiceClient payment,
            OrderEarningsSummaryRepository earnings,
            RedisGeoService geo,
            OrderEnrichmentExecutor display,
            com.eatzy.order.service.OrderTimeouts timeouts) {
        this.auth = auth;
        this.restaurants = restaurants;
        this.payment = payment;
        this.earnings = earnings;
        this.geo = geo;
        this.display = display;
        this.timeouts = timeouts;
    }

    public ResOrderDTO toResOrderDTO(Order order) {
        if (order == null) return null;
        var summary = earnings.findByOrderId(order.getId());
        return toBatchDTOs(
                        new OrderReadBatchReader.Batch(
                                List.of(order),
                                summary.map(e -> Map.of(order.getId(), e)).orElseGet(Map::of)))
                .get(0);
    }

    public List<ResOrderDTO> toBatchDTOs(OrderReadBatchReader.Batch batch) {
        if (batch.orders().isEmpty()) return List.of();
        var userIds = new LinkedHashSet<Long>();
        var driverIds = new LinkedHashSet<Long>();
        var restaurantIds = new LinkedHashSet<Long>();
        var dishes = new LinkedHashSet<Long>();
        var vouchers = new LinkedHashSet<Long>();
        for (var order : batch.orders()) {
            add(userIds, order.getCustomerId());
            add(userIds, order.getDriverId());
            add(driverIds, order.getDriverId());
            add(restaurantIds, order.getRestaurantId());
            if (order.getVoucherIds() != null)
                order.getVoucherIds().forEach(id -> add(vouchers, id));
            if (order.getOrderItems() != null)
                order.getOrderItems().stream()
                        .filter(i -> i.getDishNameSnapshot() == null)
                        .forEach(i -> add(dishes, i.getDishId()));
        }
        var tasks = new LinkedHashMap<String, Callable<Object>>();
        if (!userIds.isEmpty() || !driverIds.isEmpty())
            tasks.put(
                    "actors",
                    () ->
                            auth.orderDisplay(
                                    new OrderActorBatch.Request(
                                            List.copyOf(userIds), List.copyOf(driverIds))));
        if (!restaurantIds.isEmpty() || !dishes.isEmpty())
            tasks.put(
                    "catalog",
                    () ->
                            restaurants.orderDisplay(
                                    new OrderCatalogBatch.Request(
                                            List.copyOf(restaurantIds), List.copyOf(dishes))));
        var trackingIds =
                batch.orders().stream()
                        .filter(OrderMapper::activeTrip)
                        .map(Order::getDriverId)
                        .filter(OrderMapper::valid)
                        .distinct()
                        .toList();
        if (!trackingIds.isEmpty()) tasks.put("gps", () -> geo.getDriverLocations(trackingIds));
        // Existing read-only labels only, never a payment operation. Explicitly capture the
        // authenticated bearer; do not carry servlet/security ThreadLocals into workers.
        var authentication =
                org.springframework.security.core.context.SecurityContextHolder.getContext()
                        .getAuthentication();
        String bearer =
                authentication != null
                                && authentication.getPrincipal()
                                        instanceof org.springframework.security.oauth2.jwt.Jwt jwt
                        ? "Bearer " + jwt.getTokenValue()
                        : null;
        if (bearer != null)
            vouchers.stream()
                    .limit(10)
                    .forEach(
                            id ->
                                    tasks.put(
                                            "voucher:" + id,
                                            () -> payment.getVoucherById(id, bearer)));
        var values = display.resolve(tasks);
        OrderActorBatch actors =
                values.get("actors") instanceof OrderActorBatch a
                        ? a
                        : new OrderActorBatch(List.of(), List.of());
        OrderCatalogBatch catalog =
                values.get("catalog") instanceof OrderCatalogBatch c
                        ? c
                        : new OrderCatalogBatch(List.of(), List.of());
        var users = index(actors.users(), OrderActorBatch.User::id, userIds);
        var drivers = index(actors.drivers(), OrderActorBatch.Driver::userId, driverIds);
        var stores = index(catalog.restaurants(), OrderCatalogBatch.Restaurant::id, restaurantIds);
        var menu = index(catalog.dishes(), OrderCatalogBatch.Dish::id, dishes);
        var result = new ArrayList<ResOrderDTO>();
        for (var order : batch.orders()) {
            var dto = new ResOrderDTO();
            org.springframework.beans.BeanUtils.copyProperties(order, dto, "orderItems");
            if (order.getAssignedAt() != null)
                dto.setDriverOfferExpiresAt(order.getAssignedAt().plusSeconds(timeouts.driverAcceptSeconds()));
            dto.setDeliveryFee(money(order.getDeliveryFee()));
            dto.setTotalAmount(money(order.getTotalAmount()));
            dto.setDistance(order.getDistanceSnapshot());
            dto.setVnpayPaymentUrl(order.getPaymentUrl());
            if (order.getCreatedAt() != null && order.getDeliveredAt() != null)
                dto.setTotalTripDuration(
                        Duration.between(order.getCreatedAt(), order.getDeliveredAt()).toMinutes());
            if (valid(order.getCustomerId())) {
                var user = users.get(order.getCustomerId());
                dto.setCustomer(
                        new ResOrderDTO.Customer(
                                order.getCustomerId(),
                                user == null ? order.getCustomerNameSnapshot() : user.name(),
                                user == null ? null : user.email(),
                                user == null
                                        ? order.getCustomerPhoneSnapshot()
                                        : user.phoneNumber()));
            }
            if (valid(order.getRestaurantId())) {
                var store = stores.get(order.getRestaurantId());
                dto.setRestaurant(
                        store == null
                                ? new ResOrderDTO.Restaurant(
                                        order.getRestaurantId(),
                                        order.getRestaurantNameSnapshot(),
                                        null,
                                        null,
                                        null,
                                        null,
                                        null)
                                : new ResOrderDTO.Restaurant(
                                        store.id(),
                                        store.name(),
                                        store.slug(),
                                        store.address(),
                                        store.imageUrl(),
                                        store.latitude(),
                                        store.longitude()));
            }
            if (valid(order.getDriverId())) {
                var driver = new ResOrderDTO.Driver();
                driver.setId(order.getDriverId());
                var user = users.get(order.getDriverId());
                var profile = drivers.get(order.getDriverId());
                if (user != null) {
                    driver.setName(user.name());
                    driver.setEmail(user.email());
                    driver.setPhoneNumber(user.phoneNumber());
                }
                if (profile != null) {
                    driver.setAvatar(profile.avatar());
                    driver.setVehicleType(profile.vehicleType());
                    driver.setVehicleDetails(profile.vehicleDetails());
                    driver.setAverageRating(
                            profile.averageRating() == null
                                    ? null
                                    : profile.averageRating().toString());
                    driver.setCompletedTrips(
                            profile.completedTrips() == null
                                    ? null
                                    : profile.completedTrips().toString());
                    driver.setVehicleLicensePlate(profile.vehicleLicensePlate());
                }
                Object point =
                        values.get("gps") instanceof Map<?, ?> positions
                                ? positions.get(order.getDriverId())
                                : null;
                if (trackable(order, profile)
                        && point instanceof org.springframework.data.geo.Point p) {
                    driver.setLatitude(p.getY());
                    driver.setLongitude(p.getX());
                }
                dto.setDriver(driver);
            }
            dto.setVouchers(
                    order.getVoucherIds() == null
                            ? List.of()
                            : order.getVoucherIds().stream()
                                    .filter(OrderMapper::valid)
                                    .map(
                                            id -> {
                                                Object response = values.get("voucher:" + id);
                                                Object code =
                                                        response instanceof Map<?, ?> map
                                                                ? map.get("code")
                                                                : null;
                                                return new ResOrderDTO.Voucher(
                                                        id,
                                                        code instanceof String label
                                                                ? label
                                                                : null);
                                            })
                                    .toList());
            dto.setOrderItems(
                    order.getOrderItems() == null
                            ? List.of()
                            : order.getOrderItems().stream().map(i -> item(i, menu)).toList());
            var summary = batch.earnings().get(order.getId());
            if (summary != null) {
                dto.setRestaurantCommissionAmount(summary.getRestaurantCommissionAmount());
                dto.setRestaurantNetEarning(summary.getRestaurantNetEarning());
                dto.setDriverCommissionAmount(summary.getDriverCommissionAmount());
                dto.setDriverNetEarning(summary.getDriverNetEarning());
            } else {
                // Checkout snapshots stay authoritative even if commission settings change later.
                dto.setRestaurantNetEarning(order.getRestaurantEarningSnapshot());
                dto.setDriverNetEarning(order.getDriverEarningSnapshot());
                if (order.getRestaurantEarningSnapshot() != null && order.getSubtotal() != null)
                    dto.setRestaurantCommissionAmount(
                            order.getSubtotal().subtract(order.getRestaurantEarningSnapshot()));
                if (order.getDriverEarningSnapshot() != null && order.getDeliveryFee() != null)
                    dto.setDriverCommissionAmount(
                            order.getDeliveryFee().subtract(order.getDriverEarningSnapshot()));
            }
            result.add(dto);
        }
        return List.copyOf(result);
    }

    private static boolean activeTrip(Order o) {
        return o.getAssignedAt() == null
                && (o.getWorkflowStatus() == null || o.getWorkflowStatus().equals("ACTIVE"))
                && Set.of("DRIVER_ASSIGNED", "READY", "PICKED_UP", "ARRIVED")
                        .contains(Objects.toString(o.getOrderStatus(), ""));
    }

    private static boolean trackable(Order o, OrderActorBatch.Driver driver) {
        return driver != null
                && driver.active()
                && o.getId() != null
                && Objects.equals(o.getId(), driver.reservedOrderId())
                && activeTrip(o);
    }

    private static <T> Map<Long, T> index(List<T> rows, Function<T, Long> id, Set<Long> allowed) {
        if (rows == null) return Map.of();
        var map = new HashMap<Long, T>();
        for (T row : rows) {
            if (row == null
                    || !allowed.contains(id.apply(row))
                    || map.put(id.apply(row), row) != null) return Map.of();
        }
        return map;
    }

    private static boolean valid(Long id) {
        return id != null && id > 0;
    }

    private static void add(Set<Long> ids, Long id) {
        if (valid(id)) ids.add(id);
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    public ResOrderItemDTO toResOrderItemDTO(OrderItem item) {
        return item(item, Map.of());
    }

    private ResOrderItemDTO item(OrderItem item, Map<Long, OrderCatalogBatch.Dish> dishes) {
        var dto = new ResOrderItemDTO();
        dto.setId(item.getId());
        dto.setQuantity(item.getQuantity());
        dto.setPriceAtPurchase(item.getPriceAtPurchase());
        if (valid(item.getDishId())) {
            var live = dishes.get(item.getDishId());
            dto.setDish(
                    new ResOrderItemDTO.Dish(
                            item.getDishId(),
                            item.getDishNameSnapshot() != null
                                    ? item.getDishNameSnapshot()
                                    : live == null ? null : live.name(),
                            item.getDishNameSnapshot() != null
                                    ? item.getUnitPriceSnapshot()
                                    : live == null ? null : live.price()));
        }
        dto.setOrderItemOptions(
                item.getOrderItemOptions() == null
                        ? List.of()
                        : item.getOrderItemOptions().stream()
                                .map(this::toResOrderItemOptionDTO)
                                .toList());
        return dto;
    }

    public ResOrderItemOptionDTO toResOrderItemOptionDTO(OrderItemOption option) {
        var dto = new ResOrderItemOptionDTO();
        dto.setId(option.getId());
        dto.setOptionName(option.getOptionName());
        dto.setPriceAtPurchase(option.getPriceAtPurchase());
        if (valid(option.getMenuOptionId()))
            dto.setMenuOption(
                    new ResOrderItemOptionDTO.MenuOption(
                            option.getMenuOptionId(),
                            option.getOptionName(),
                            option.getPriceAtPurchase()));
        return dto;
    }
}
