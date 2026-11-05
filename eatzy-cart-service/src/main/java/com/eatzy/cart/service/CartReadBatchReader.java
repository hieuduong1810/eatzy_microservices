package com.eatzy.cart.service;

import com.eatzy.cart.domain.Cart;
import com.eatzy.cart.repository.CartRepository;

import jakarta.persistence.*;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
public class CartReadBatchReader {
    public record PageBatch(List<Cart> carts, Pageable pageable, long total, int pages) {}

    private final CartRepository carts;
    @PersistenceContext private EntityManager em;

    public CartReadBatchReader(CartRepository carts) {
        this.carts = carts;
    }

    public List<Cart> list(Long customer) {
        var rows =
                carts.findBy(
                        owner(customer),
                        q -> q.sortBy(Sort.by(Sort.Direction.DESC, "id")).limit(101).all());
        if (rows.size() > 100) throw tooLarge();
        return hydrate(rows);
    }

    public Cart detail(Long id, Long customer) {
        return carts.findOne(owner(customer).and((root, q, cb) -> cb.equal(root.get("id"), id)))
                .map(c -> hydrate(List.of(c)).get(0))
                .orElse(null);
    }

    public PageBatch page(Specification<Cart> scope, Pageable requested) {
        if (requested == null || requested.isUnpaged()) requested = PageRequest.of(0, 20);
        for (var sort : requested.getSort())
            if (!Set.of("id", "createdAt", "updatedAt", "restaurantId")
                    .contains(sort.getProperty()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cart sort");
        var sorting =
                requested.getSort().isUnsorted()
                        ? Sort.by(Sort.Direction.DESC, "id")
                        : requested.getSort();
        if (sorting.getOrderFor("id") == null)
            sorting = sorting.and(Sort.by(Sort.Direction.DESC, "id"));
        var pageable =
                PageRequest.of(
                        requested.getPageNumber(), Math.min(100, requested.getPageSize()), sorting);
        var page = carts.findAll(scope, pageable);
        return new PageBatch(
                hydrate(page.getContent()),
                pageable,
                page.getTotalElements(),
                page.getTotalPages());
    }

    private List<Cart> hydrate(List<Cart> rows) {
        if (rows.isEmpty()) return List.of();
        var ids = rows.stream().map(Cart::getId).toList();
        var bounds = carts.readBounds(ids);
        if (bounds.getItems() > 1000 || bounds.getOptions() > 5000) throw tooLarge();
        em.createQuery(
                        "select distinct c from Cart c left join fetch c.cartItems where c.id in"
                                + " :ids",
                        Cart.class)
                .setParameter("ids", ids)
                .getResultList();
        em.createQuery(
                        "select distinct i from CartItem i left join fetch i.cartItemOptions where"
                                + " i.cart.id in :ids",
                        com.eatzy.cart.domain.CartItem.class)
                .setParameter("ids", ids)
                .getResultList();
        return List.copyOf(rows);
    }

    private static Specification<Cart> owner(Long customer) {
        return (root, q, cb) -> cb.equal(root.get("customerId"), customer);
    }

    private static ResponseStatusException tooLarge() {
        return new ResponseStatusException(
                HttpStatus.PAYLOAD_TOO_LARGE,
                "Cart batch exceeds supported limits; use pagination or replace the cart");
    }
}
