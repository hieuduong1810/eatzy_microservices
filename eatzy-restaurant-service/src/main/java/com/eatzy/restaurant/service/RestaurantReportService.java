package com.eatzy.restaurant.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.restaurant.client.InteractionServiceClient;
import com.eatzy.restaurant.client.OrderServiceClient;
import com.eatzy.restaurant.client.dto.OrderClientDTO;
import com.eatzy.restaurant.client.dto.ReviewClientDTO;
import com.eatzy.restaurant.domain.Dish;
import com.eatzy.restaurant.dto.res.report.*;
import com.eatzy.restaurant.repository.DishRepository;
import com.eatzy.restaurant.repository.RestaurantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class RestaurantReportService {

    private static final Logger log = LoggerFactory.getLogger(RestaurantReportService.class);

    /** Report days are Vietnam days; the containers run in UTC. */
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Page size of OrderServiceClient.getReportPage. */
    static final int REPORT_PAGE_SIZE = 500;
    static final int MAX_REPORT_PAGES = 20;

    private final RestaurantRepository restaurantRepository;
    private final DishRepository dishRepository;
    private final OrderServiceClient orderServiceClient;
    private final InteractionServiceClient interactionServiceClient;
    private final com.eatzy.restaurant.ops.service.CookablePortions cookablePortions;

    public RestaurantReportService(RestaurantRepository restaurantRepository,
            DishRepository dishRepository,
            OrderServiceClient orderServiceClient,
            InteractionServiceClient interactionServiceClient,
            com.eatzy.restaurant.ops.service.CookablePortions cookablePortions) {
        this.cookablePortions = cookablePortions;
        this.restaurantRepository = restaurantRepository;
        this.dishRepository = dishRepository;
        this.orderServiceClient = orderServiceClient;
        this.interactionServiceClient = interactionServiceClient;
    }

    public FullReportDTO getFullReport(Long restaurantId, Instant startDate, Instant endDate)
            throws IdInvalidException {
        validateRestaurant(restaurantId);

        List<OrderClientDTO> orders = loadOrders(restaurantId, startDate, endDate);
        var reviewStats=interactionServiceClient.statistics(restaurantId,startDate,endDate);
        if(reviewStats==null)throw dependencyFailure();

        FullReportDTO report = new FullReportDTO();

        // Revenue & Orders
        calculateRevenueAndOrders(orders, report);

        // Reviews
        report.setTotalReviews(reviewStats.totalReviews());report.setAverageRating(reviewStats.averageRating());

        // Charts
        report.setRevenueChart(generateRevenueChart(orders, startDate, endDate));
        report.setOrderStatusBreakdown(generateOrderStatusBreakdown(orders));

        // Top Dish
        report.setTopPerformingDish(calculateTopDish(orders));

        return report;
    }

    public List<RevenueReportItemDTO> getRevenueReport(Long restaurantId, Instant startDate, Instant endDate)
            throws IdInvalidException {
        validateRestaurant(restaurantId);
        List<OrderClientDTO> orders = loadOrders(restaurantId, startDate, endDate);
        return generateRevenueChart(orders, startDate, endDate);
    }

    public List<OrderReportItemDTO> getOrdersReport(Long restaurantId, Instant startDate, Instant endDate)
            throws IdInvalidException {
        validateRestaurant(restaurantId);
        List<OrderClientDTO> orders = loadOrders(restaurantId, startDate, endDate);

        return orders.stream().map(order -> {
            OrderReportItemDTO item = new OrderReportItemDTO();
            item.setId(order.getId());
            item.setOrderCode("EZ" + order.getId());
            if (order.getCustomer() != null) {
                item.setCustomerName(order.getCustomer().getName());
                item.setCustomerPhone(order.getCustomer().getPhoneNumber());
            }
            item.setOrderTime(order.getCreatedAt());
            item.setDeliveredTime(order.getDeliveredAt());
            item.setStatus(order.getOrderStatus());
            item.setPaymentMethod(order.getPaymentMethod());
            item.setPaymentStatus(order.getPaymentStatus());
            item.setSubtotal(order.getSubtotal());
            item.setDeliveryFee(order.getDeliveryFee());
            item.setDiscountAmount(order.getDiscountAmount());
            item.setTotalAmount(order.getTotalAmount());

            int itemsCount = 0;
            if (order.getOrderItems() != null) {
                itemsCount = order.getOrderItems().stream().mapToInt(OrderClientDTO.OrderItem::getQuantity).sum();
            }
            item.setItemsCount(itemsCount);
            item.setCancellationReason(order.getCancellationReason());
            return item;
        }).collect(Collectors.toList());
    }

    public MenuSummaryDTO getMenuReport(Long restaurantId)
            throws IdInvalidException {
        validateRestaurant(restaurantId);
        var sales=orderServiceClient.dishSales(restaurantId);
        if(sales==null)throw dependencyFailure();
        List<Dish> allDishes = dishRepository.findByRestaurantId(restaurantId);
        MenuSummaryDTO summary = new MenuSummaryDTO();
        summary.setTotalDishes(allDishes.size());
        Map<Long, Integer> cookable = cookablePortions.of(allDishes.stream().map(Dish::getId).toList());
        int active = (int) allDishes.stream()
                .filter(d -> d.getAvailabilityQuantity() > 0 && cookable.getOrDefault(d.getId(), 1) > 0).count();
        summary.setActiveDishes(active);
        summary.setOutOfStockDishes(allDishes.size() - active);

        Map<Long, Integer> dishOrderCounts = new HashMap<>();
        Map<Long, BigDecimal> dishRevenue = new HashMap<>();

        for(var sale:sales){dishOrderCounts.put(sale.dishId(),Math.toIntExact(sale.quantity()));dishRevenue.put(sale.dishId(),sale.revenue());}

        List<MenuAnalyticsItemDTO> analyticsItems = new ArrayList<>();
        for (Dish dish : allDishes) {
            MenuAnalyticsItemDTO item = new MenuAnalyticsItemDTO();
            item.setDishId(dish.getId());
            item.setDishName(dish.getName());
            item.setCategoryId(dish.getCategory() != null ? dish.getCategory().getId() : null);
            item.setCategoryName(dish.getCategory() != null ? dish.getCategory().getName() : "Không phân loại");
            item.setImageUrl(dish.getImageUrl());
            item.setPrice(dish.getPrice());

            item.setTotalOrdered(dishOrderCounts.getOrDefault(dish.getId(), 0));
            item.setTotalRevenue(dishRevenue.getOrDefault(dish.getId(), BigDecimal.ZERO));

            // Dish reviews and comparable-period trends have no source in the current domain.
            item.setAverageRating(null);item.setReviewCount(null);item.setTrend(null);item.setTrendPercent(null);

            analyticsItems.add(item);
        }

        analyticsItems.sort((a, b) -> b.getTotalOrdered().compareTo(a.getTotalOrdered()));

        summary.setTopSellingDishes(analyticsItems.stream().limit(5).collect(Collectors.toList()));
        summary.setLowPerformingDishes(
                analyticsItems.stream().filter(a -> a.getTotalOrdered() < 5).limit(5).collect(Collectors.toList()));

        // Category Breakdown
        Map<String, CategoryAnalyticsItemDTO> categoryMap = new HashMap<>();
        for (MenuAnalyticsItemDTO item : analyticsItems) {
            String catName = item.getCategoryName();
            CategoryAnalyticsItemDTO cat = categoryMap.computeIfAbsent(catName, k -> {
                CategoryAnalyticsItemDTO c = new CategoryAnalyticsItemDTO();
                c.setCategoryId(item.getCategoryId());
                c.setCategoryName(k);
                c.setTotalDishes(0);
                c.setTotalOrdered(0);
                c.setTotalRevenue(BigDecimal.ZERO);
                return c;
            });
            cat.setTotalDishes(cat.getTotalDishes() + 1);
            cat.setTotalOrdered(cat.getTotalOrdered() + item.getTotalOrdered());
            cat.setTotalRevenue(cat.getTotalRevenue().add(item.getTotalRevenue()));
        }

        BigDecimal totalMenuRevenue = categoryMap.values().stream()
                .map(CategoryAnalyticsItemDTO::getTotalRevenue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<CategoryAnalyticsItemDTO> catList = new ArrayList<>(categoryMap.values());
        for (CategoryAnalyticsItemDTO cat : catList) {
            if (totalMenuRevenue.compareTo(BigDecimal.ZERO) > 0) {
                cat.setPercentOfTotal(cat.getTotalRevenue()
                        .multiply(new BigDecimal(100))
                        .divide(totalMenuRevenue, 1, RoundingMode.HALF_UP));
            } else {
                cat.setPercentOfTotal(BigDecimal.ZERO);
            }
        }
        summary.setCategoryBreakdown(catList);

        return summary;
    }

    public ReviewSummaryDTO getReviewReport(Long restaurantId)
            throws IdInvalidException {
        validateRestaurant(restaurantId);
        var stats=interactionServiceClient.statistics(restaurantId,null,null);
        var page=interactionServiceClient.recent("restaurant",restaurantId,1,10);
        if(stats==null || page==null || page.result()==null)throw dependencyFailure();
        List<ReviewClientDTO> reviews=page.result();
        ReviewSummaryDTO summary=new ReviewSummaryDTO();
        summary.setTotalReviews(stats.totalReviews());summary.setAverageRating(stats.averageRating());
        summary.setRatingDistribution(new RatingDistributionDTO(stats.oneStar(),stats.twoStars(),stats.threeStars(),stats.fourStars(),stats.fiveStars()));
        summary.setResponseRate(stats.totalReviews()==0?BigDecimal.ZERO:BigDecimal.valueOf(stats.repliedCount()).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(stats.totalReviews()),1,RoundingMode.HALF_UP));
        summary.setAverageResponseTime(null);

        List<ReviewReportItemDTO> recent = reviews.stream()
                .sorted(Comparator.comparing(ReviewClientDTO::getCreatedAt).reversed())
                .limit(10)
                .map(r -> {
                    ReviewReportItemDTO item = new ReviewReportItemDTO();
                    item.setId(r.getId());
                    if (r.getOrder() != null) {
                        item.setOrderId(r.getOrder().getId());
                        item.setOrderCode("EZ" + r.getOrder().getId());
                    }
                    if (r.getCustomer() != null) {
                        item.setCustomerName(r.getCustomer().getName());
                    }
                    item.setRating(r.getRating());
                    item.setComment(r.getComment());
                    item.setReply(r.getReply());
                    item.setCreatedAt(r.getCreatedAt());
                    // Dish names not easily available from Review directly without order items
                    item.setDishNames(Collections.emptyList());
                    return item;
                }).collect(Collectors.toList());

        summary.setRecentReviews(recent);
        return summary;
    }

    /** Reads every order of the period in pages, newest first. Never returns a partial report. */
    private List<OrderClientDTO> loadOrders(Long restaurantId, Instant startDate, Instant endDate) {
        List<OrderClientDTO> all = new ArrayList<>();
        Long beforeId = null;
        for (int page = 0; page < MAX_REPORT_PAGES; page++) {
            List<OrderClientDTO> rows = orderServiceClient.getReportPage(restaurantId, startDate, endDate, beforeId);
            if (rows == null) throw dependencyFailure();
            all.addAll(rows);
            if (rows.size() < REPORT_PAGE_SIZE) {
                all.sort(Comparator.comparing(OrderClientDTO::getCreatedAt).reversed());
                return all;
            }
            beforeId = rows.get(rows.size() - 1).getId();
        }
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.PAYLOAD_TOO_LARGE,
                "Report exceeds " + MAX_REPORT_PAGES * REPORT_PAGE_SIZE + " orders; select a smaller date range");
    }

    private void calculateRevenueAndOrders(List<OrderClientDTO> orders, FullReportDTO report) {
        BigDecimal totalRev = BigDecimal.ZERO;
        BigDecimal netRev = BigDecimal.ZERO;
        int completed = 0;
        int cancelled = 0;

        for (OrderClientDTO order : orders) {
            if ("DELIVERED".equals(order.getOrderStatus())) {
                if(order.getSubtotal()==null || order.getRestaurantNetEarning()==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Historical report earnings require reconciliation");
                completed++;
                totalRev = totalRev.add(order.getSubtotal() != null ? order.getSubtotal() : BigDecimal.ZERO);
                netRev = netRev.add(
                        order.getRestaurantNetEarning() != null ? order.getRestaurantNetEarning() : BigDecimal.ZERO);
            } else if ("REJECTED".equals(order.getOrderStatus()) || "CANCELLED".equals(order.getOrderStatus())) {
                cancelled++;
            }
        }

        report.setTotalOrders(orders.size());
        report.setCompletedOrders(completed);
        report.setCancelledOrders(cancelled);
        report.setTotalRevenue(totalRev);
        report.setNetRevenue(netRev);

        if (orders.isEmpty()) {
            report.setCancelRate(BigDecimal.ZERO);
            report.setAverageOrderValue(BigDecimal.ZERO);
        } else {
            report.setCancelRate(
                    BigDecimal.valueOf((double) cancelled * 100 / orders.size()).setScale(1, RoundingMode.HALF_UP));
            if (completed > 0) {
                report.setAverageOrderValue(totalRev.divide(new BigDecimal(completed), 0, RoundingMode.HALF_UP));
            } else {
                report.setAverageOrderValue(BigDecimal.ZERO);
            }
        }
    }

    private void calculateReviews(List<ReviewClientDTO> reviews, FullReportDTO report) {
        report.setTotalReviews(reviews.size());
        if (reviews.isEmpty()) {
            report.setAverageRating(BigDecimal.ZERO);
        } else {
            double avg = reviews.stream().mapToInt(ReviewClientDTO::getRating).average().orElse(0);
            report.setAverageRating(BigDecimal.valueOf(avg).setScale(1, RoundingMode.HALF_UP));
        }
    }

    private List<RevenueReportItemDTO> generateRevenueChart(List<OrderClientDTO> orders, Instant startDate,
            Instant endDate) {
        if (startDate == null || endDate == null)
            return Collections.emptyList();

        LocalDate start = startDate.atZone(ZONE).toLocalDate();
        LocalDate end = endDate.atZone(ZONE).toLocalDate();

        Map<LocalDate, RevenueReportItemDTO> map = new TreeMap<>();
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            map.put(date, RevenueReportItemDTO.builder()
                    .date(date)
                    .foodRevenue(BigDecimal.ZERO)
                    .deliveryFee(BigDecimal.ZERO)
                    .discountAmount(BigDecimal.ZERO)
                    .commissionAmount(BigDecimal.ZERO)
                    .netRevenue(BigDecimal.ZERO)
                    .totalOrders(0)
                    .build());
        }

        for (OrderClientDTO order : orders) {
            if ("DELIVERED".equals(order.getOrderStatus())) {
                if(order.getSubtotal()==null || order.getRestaurantNetEarning()==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Historical report earnings require reconciliation");
                LocalDate orderDate = order.getCreatedAt().atZone(ZONE).toLocalDate();
                RevenueReportItemDTO item = map.get(orderDate);
                if (item != null) {
                    item.setFoodRevenue(item.getFoodRevenue()
                            .add(order.getSubtotal() != null ? order.getSubtotal() : BigDecimal.ZERO));
                    item.setDeliveryFee(item.getDeliveryFee()
                            .add(order.getDeliveryFee() != null ? order.getDeliveryFee() : BigDecimal.ZERO));
                    item.setDiscountAmount(item.getDiscountAmount()
                            .add(order.getDiscountAmount() != null ? order.getDiscountAmount() : BigDecimal.ZERO));
                    item.setCommissionAmount(item.getCommissionAmount()
                            .add(order.getRestaurantCommissionAmount() != null ? order.getRestaurantCommissionAmount()
                                    : BigDecimal.ZERO));
                    item.setNetRevenue(item.getNetRevenue()
                            .add(order.getRestaurantNetEarning() != null ? order.getRestaurantNetEarning()
                                    : BigDecimal.ZERO));
                    item.setTotalOrders(item.getTotalOrders() + 1);
                }
            }
        }

        return new ArrayList<>(map.values());
    }

    private List<OrderStatusBreakdownDTO> generateOrderStatusBreakdown(List<OrderClientDTO> orders) {
        if (orders.isEmpty())
            return Collections.emptyList();

        Map<String, Integer> counts = new HashMap<>();
        for (OrderClientDTO order : orders) {
            String status = order.getOrderStatus() != null ? order.getOrderStatus() : "UNKNOWN";
            counts.put(status, counts.getOrDefault(status, 0) + 1);
        }

        List<OrderStatusBreakdownDTO> list = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            OrderStatusBreakdownDTO dto = new OrderStatusBreakdownDTO();
            dto.setStatus(entry.getKey());
            dto.setCount(entry.getValue());
            dto.setPercent(BigDecimal.valueOf((double) entry.getValue() * 100 / orders.size()).setScale(1,
                    RoundingMode.HALF_UP));
            list.add(dto);
        }
        return list;
    }

    private String calculateTopDish(List<OrderClientDTO> orders) {
        Map<Long, Integer> dishCounts = new HashMap<>();
        for (OrderClientDTO order : orders) {
            if ("DELIVERED".equals(order.getOrderStatus()) && order.getOrderItems() != null) {
                for (OrderClientDTO.OrderItem item : order.getOrderItems()) {
                    if (item.getDishId() != null) {
                        dishCounts.put(item.getDishId(),
                                dishCounts.getOrDefault(item.getDishId(), 0) + item.getQuantity());
                    }
                }
            }
        }

        if (dishCounts.isEmpty())
            return "N/A";

        Long topDishId = Collections.max(dishCounts.entrySet(), Map.Entry.comparingByValue()).getKey();
        Optional<Dish> dish = dishRepository.findById(topDishId);
        return dish.map(Dish::getName).orElse("Unknown Dish");
    }

    private void validateRestaurant(Long id) throws IdInvalidException {
        if (!restaurantRepository.existsById(id)) {
            throw new IdInvalidException("Restaurant not found");
        }
    }

    private org.springframework.web.server.ResponseStatusException dependencyFailure(){return new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Report dependency unavailable");}
}
