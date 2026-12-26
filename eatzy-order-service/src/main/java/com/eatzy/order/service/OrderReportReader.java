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
    static final int PAGE_SIZE = 500;

    private final OrderRepository orders;
    private final OrderEarningsSummaryRepository earnings;

    public OrderReportReader(OrderRepository orders, OrderEarningsSummaryRepository earnings) {
        this.orders = orders;
        this.earnings = earnings;
    }

    @Transactional(readOnly = true)
    public List<ResOrderDTO> read(Long restaurant, Instant start, Instant end) {
        requireBoundedRange(start, end);
        var rows =
                orders.findByRestaurantIdAndCreatedAtBetweenOrderByCreatedAtDesc(
                        restaurant, start, end, PageRequest.of(0, PAGE_SIZE + 1));
        if (rows.size() > PAGE_SIZE)
            throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Report exceeds 500 orders; select a smaller date range");
        return toReport(rows);
    }

    /**
     * One page of the same report, highest order id first. Pass the last id of a page as {@code
     * beforeId} to read the next one; a page shorter than {@link #PAGE_SIZE} is the last. Paging by id
     * keeps pages stable while new orders arrive.
     */
    @Transactional(readOnly = true)
    public List<ResOrderDTO> readPage(Long restaurant, Instant start, Instant end, Long beforeId) {
        requireBoundedRange(start, end);
        return toReport(
                orders.findByRestaurantIdAndCreatedAtBetweenAndIdLessThanOrderByIdDesc(
                        restaurant,
                        start,
                        end,
                        beforeId == null ? Long.MAX_VALUE : beforeId,
                        PageRequest.of(0, PAGE_SIZE)));
    }

    private static void requireBoundedRange(Instant start, Instant end) {
        if (start == null
                || end == null
                || start.isAfter(end)
                || Duration.between(start, end).compareTo(Duration.ofDays(31)) > 0)
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Report requires an ordered date range of at most 31 days");
    }

    private List<ResOrderDTO> toReport(List<com.eatzy.order.domain.Order> rows) {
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
