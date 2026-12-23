package com.eatzy.order.service;

import com.eatzy.order.domain.*;
import com.eatzy.order.repository.*;

import jakarta.persistence.*;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.stream.Collectors;

/** Bounded SQL snapshot; no HTTP/Redis work and no collection fetch-join pagination. */
@Service
@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
public class OrderReadBatchReader {
    public record Batch(List<Order> orders, Map<Long, OrderEarningsSummary> earnings) {}

    public record PageBatch(Batch batch, Pageable pageable, long total, int pages) {}

    private final OrderRepository orders;
    private final OrderEarningsSummaryRepository earnings;
    @PersistenceContext private EntityManager em;

    public OrderReadBatchReader(OrderRepository orders, OrderEarningsSummaryRepository earnings) {
        this.orders = orders;
        this.earnings = earnings;
    }

    public PageBatch page(Specification<Order> scope, Pageable requested) {
        var p = bounded(requested);
        var page = orders.findAll(scope, p);
        return new PageBatch(
                hydrate(page.getContent()), p, page.getTotalElements(), page.getTotalPages());
    }

    public Batch list(Specification<Order> scope) {
        var rows =
                orders.findBy(
                        scope,
                        q ->
                                q.sortBy(Sort.by(Sort.Direction.DESC, "createdAt", "id"))
                                        .limit(101)
                                        .all());
        if (rows.size() > 100)
            throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Order list exceeds 100; use the paginated order endpoint");
        return hydrate(rows);
    }

    public Batch detail(Long id) {
        return hydrate(orders.findById(id).map(List::of).orElseGet(List::of));
    }

    public Batch active(Long driver) {
        return hydrate(
                Optional.ofNullable(
                                orders.findFirstByDriverIdAndOrderStatusIn(
                                        driver,
                                        List.of(
                                                "DRIVER_ASSIGNED",
                                                "READY",
                                                "PICKED_UP",
                                                "ARRIVED")))
                        .map(List::of)
                        .orElseGet(List::of));
    }

    private Pageable bounded(Pageable p) {
        if (p == null || p.isUnpaged()) p = PageRequest.of(0, 20);
        var allowed =
                Set.of(
                        "id",
                        "createdAt",
                        "preparingAt",
                        "deliveredAt",
                        "orderStatus",
                        "paymentStatus",
                        "paymentMethod",
                        "customerId",
                        "driverId",
                        "restaurantId",
                        "subtotal",
                        "totalAmount");
        Sort sort =
                p.getSort().isSorted() ? p.getSort() : Sort.by(Sort.Direction.DESC, "createdAt");
        if (sort.stream().anyMatch(o -> !allowed.contains(o.getProperty())))
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Sort by a persisted order field");
        if (sort.getOrderFor("id") == null) sort = sort.and(Sort.by(Sort.Direction.DESC, "id"));
        return PageRequest.of(p.getPageNumber(), Math.min(p.getPageSize(), 100), sort);
    }

    private Batch hydrate(List<Order> rows) {
        if (rows.isEmpty()) return new Batch(List.of(), Map.of());
        var ids = rows.stream().map(Order::getId).toList();
        var bounds = orders.readBounds(ids);
        if (bounds.getItemCount() > 1000
                || bounds.getOptionCount() > 5000
                || bounds.getVoucherCount() > 1000)
            throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Order response contains too many items/options; select a smaller page or date"
                        + " range");
        // Initialize each bag in a separate query. Never join multiple bags or paginate a join.
        em.createQuery(
                        "select distinct o from Order o left join fetch o.voucherIds where o.id in"
                            + " :ids",
                        Order.class)
                .setParameter("ids", ids)
                .getResultList();
        em.createQuery(
                        "select distinct o from Order o left join fetch o.orderItems where o.id in"
                            + " :ids",
                        Order.class)
                .setParameter("ids", ids)
                .getResultList();
        em.createQuery(
                        "select distinct i from OrderItem i left join fetch i.orderItemOptions"
                            + " where i.order.id in :ids",
                        OrderItem.class)
                .setParameter("ids", ids)
                .getResultList();
        var summaries =
                earnings.findByOrderIdIn(ids).stream()
                        .collect(Collectors.toMap(e -> e.getOrder().getId(), e -> e));
        return new Batch(List.copyOf(rows), Map.copyOf(summaries));
    }
}
