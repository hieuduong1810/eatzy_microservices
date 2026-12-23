package com.eatzy.order.service;

import com.eatzy.order.domain.Order;
import com.eatzy.order.repository.OrderRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrderSnapshotReader {
    private final OrderRepository orders;

    public OrderSnapshotReader(OrderRepository orders) {
        this.orders = orders;
    }

    @Transactional(
            readOnly = true,
            propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public Order read(Long id) {
        Order order =
                orders.findById(id)
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.NOT_FOUND, "Order not found"));
        order.getVoucherIds().size();
        order.getOrderItems().forEach(i -> i.getOrderItemOptions().size());
        return order;
    }
}
