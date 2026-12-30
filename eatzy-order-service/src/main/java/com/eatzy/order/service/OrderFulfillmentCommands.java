package com.eatzy.order.service;

import com.eatzy.common.event.OrderStatusChangedEvent;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.order.designpattern.state.OrderStateMachine;
import com.eatzy.order.domain.Order;
import com.eatzy.order.kafka.OrderEventProducer;
import com.eatzy.order.repository.OrderRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** Local state and outbox only. Response enrichment runs after this transaction commits. */
@Service
@Transactional(rollbackFor = Exception.class)
public class OrderFulfillmentCommands {
    private final OrderRepository orders;
    private final OrderEventProducer events;

    public OrderFulfillmentCommands(OrderRepository orders, OrderEventProducer events) {
        this.orders = orders;
        this.events = events;
    }

    public void accept(Long id) throws IdInvalidException {
        transition(id, "PREPARING", null, "Restaurant accepted order");
    }

    public void ready(Long id) throws IdInvalidException {
        transition(id, "READY", null, "Your food is ready");
    }

    public void pickUp(Long id, Long driver) throws IdInvalidException {
        transition(id, "PICKED_UP", driver, "Your driver has the food and is coming to you");
    }

    public void arrive(Long id, Long driver) throws IdInvalidException {
        transition(id, "ARRIVED", driver, "Your driver has arrived!");
    }

    private void transition(Long id, String target, Long driver, String message)
            throws IdInvalidException {
        Order order =
                orders.findForUpdate(id)
                        .orElseThrow(() -> new IdInvalidException("Order not found"));
        OrderSagaService.requireActive(order);
        if (!"COD".equals(order.getPaymentMethod()) && !"PAID".equals(order.getPaymentStatus()))
            throw new IdInvalidException("Confirmed payment is required before fulfillment");
        if (target.equals("PICKED_UP") || target.equals("ARRIVED")) {
            if (driver == null || !driver.equals(order.getDriverId()))
                throw new IdInvalidException("This order is not assigned to you");
            if (order.getAssignedAt() != null)
                throw new IdInvalidException("Driver has not accepted this order");
        }
        if (target.equals(order.getOrderStatus())) return; // Retry of an already committed step.
        String previous = order.getOrderStatus();
        OrderStateMachine.transition(previous, target);
        order.setOrderStatus(target);
        if (target.equals("PREPARING")) order.setPreparingAt(Instant.now());
        events.publishOrderStatusEvent(OrderStatusEvents.record(order, previous));
        events.publishOrderStatusChanged(
                new OrderStatusChangedEvent(
                        order.getId(),
                        previous,
                        target,
                        order.getCustomerId(),
                        order.getRestaurantId(),
                        order.getDriverId(),
                        message));
    }
}
