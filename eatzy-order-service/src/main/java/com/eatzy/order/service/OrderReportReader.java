package com.eatzy.order.service;

import com.eatzy.order.dto.response.*;
import com.eatzy.order.repository.*;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** Bounded database snapshot. Never enriches a historical report through per-order HTTP calls. */
@Service
public class OrderReportReader {
    private final OrderRepository orders;
    private final OrderEarningsSummaryRepository earnings;

    public OrderReportReader(OrderRepository orders, OrderEarningsSummaryRepository earnings) {
        this.orders = orders;
        this.earnings = earnings;
    }

    @Transactional(readOnly = true)
    public List<ResOrderDTO> read(Long restaurant, Instant start, Instant end) {
        if (start == null
                || end == null
                || start.isAfter(end)
                || Duration.between(start, end).compareTo(Duration.ofDays(31)) > 0)
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Report requires an ordered date range of at most 31 days");
        var rows =
                orders.findByRestaurantIdAndCreatedAtBetweenOrderByCreatedAtDesc(
                        restaurant, start, end, PageRequest.of(0, 501));
        if (rows.size() > 500)
            throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Report exceeds 500 orders; select a smaller date range");
        if (rows.isEmpty()) return List.of();
        var summaries =
                earnings
                        .findByOrderIdIn(
                                rows.stream().map(com.eatzy.order.domain.Order::getId).toList())
                        .stream()
                        .collect(Collectors.toMap(e -> e.getOrder().getId(), e -> e));
        return rows.stream()
                .map(
                        o -> {
                            var dto = new ResOrderDTO();
                            org.springframework.beans.BeanUtils.copyProperties(
                                    o,
                                    dto,
                                    "orderItems",
                                    "vouchers",
                                    "customer",
                                    "driver",
                                    "restaurant");
                            dto.setCustomer(
                                    new ResOrderDTO.Customer(
                                            o.getCustomerId(),
                                            o.getCustomerNameSnapshot(),
                                            null,
                                            o.getCustomerPhoneSnapshot()));
                            dto.setRestaurantNetEarning(o.getRestaurantEarningSnapshot());
                            var summary = summaries.get(o.getId());
                            if (summary != null) {
                                dto.setRestaurantNetEarning(summary.getRestaurantNetEarning());
                                dto.setRestaurantCommissionAmount(
                                        summary.getRestaurantCommissionAmount());
                            }
                            dto.setOrderItems(
                                    o.getOrderItems() == null
                                            ? List.of()
                                            : o.getOrderItems().stream()
                                                    .map(
                                                            i -> {
                                                                var item = new ResOrderItemDTO();
                                                                item.setId(i.getId());
                                                                item.setQuantity(i.getQuantity());
                                                                item.setPriceAtPurchase(
                                                                        i.getPriceAtPurchase());
                                                                item.setDish(
                                                                        new ResOrderItemDTO.Dish(
                                                                                i.getDishId(),
                                                                                i
                                                                                        .getDishNameSnapshot(),
                                                                                i
                                                                                        .getUnitPriceSnapshot()));
                                                                return item;
                                                            })
                                                    .toList());
                            return dto;
                        })
                .toList();
    }
}
