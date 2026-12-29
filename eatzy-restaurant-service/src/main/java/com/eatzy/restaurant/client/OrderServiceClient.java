package com.eatzy.restaurant.client;

import com.eatzy.restaurant.client.dto.OrderClientDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Instant;
import java.util.List;

@FeignClient(name = "eatzy-order-service")
public interface OrderServiceClient {
        record DishSales(Long dishId,long quantity,java.math.BigDecimal revenue){}
        @GetMapping("/api/v1/internal/orders/restaurant/{restaurantId}/dish-sales")
        List<DishSales> dishSales(@PathVariable("restaurantId") Long restaurantId);

        record DeliveredCount(Long restaurantId, long orders) {}
        @GetMapping("/api/v1/internal/orders/restaurant/delivered-counts")
        List<DeliveredCount> deliveredCounts();

        /** Up to 500 orders, highest id first; pass the last id as beforeId for the next page. */
        @GetMapping("/api/v1/orders/restaurant/{restaurantId}/report-page")
        List<OrderClientDTO> getReportPage(
                        @PathVariable("restaurantId") Long restaurantId,
                        @RequestParam("startDate") Instant startDate,
                        @RequestParam("endDate") Instant endDate,
                        @RequestParam(value = "beforeId", required = false) Long beforeId);

        @GetMapping("/api/v1/orders/restaurant/{restaurantId}")
        com.eatzy.common.dto.ResultPaginationDTO getOrdersByRestaurant(
                        @PathVariable("restaurantId") Long restaurantId,
                        @RequestParam("page") int page,
                        @RequestParam("size") int size);
}
