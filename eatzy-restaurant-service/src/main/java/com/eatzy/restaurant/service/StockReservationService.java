package com.eatzy.restaurant.service;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.restaurant.domain.StockReservation;
import com.eatzy.restaurant.dto.req.MenuQuoteRequest;
import com.eatzy.restaurant.ops.service.CookablePortions;
import com.eatzy.restaurant.ops.service.SoldOutLog;
import com.eatzy.restaurant.repository.DishRepository;
import com.eatzy.restaurant.repository.StockReservationRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Supplier;

/**
 * Available stock is reduced on reservation. Cancel restores it; consuming a reservation does not
 * reduce it again.
 */
@Service
public class StockReservationService {
    public record Request(
            Long restaurantId, List<MenuQuoteRequest.Item> items, BigDecimal subtotal) {}

    private final StockReservationRepository reservations;
    private final DishRepository dishes;
    private final MenuQuoteService quotes;
    private final CookablePortions portions;
    private final SoldOutLog soldOut;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    public StockReservationService(
            StockReservationRepository reservations,
            DishRepository dishes,
            MenuQuoteService quotes,
            CookablePortions portions,
            SoldOutLog soldOut,
            ObjectMapper json,
            PlatformTransactionManager manager) {
        this.reservations = reservations;
        this.dishes = dishes;
        this.quotes = quotes;
        this.portions = portions;
        this.soldOut = soldOut;
        this.json = json;
        this.tx = new TransactionTemplate(manager);
    }

    public Map<String, Object> reserve(Long orderId, Request request) {
        validId(orderId);
        if (request == null
                || request.restaurantId() == null
                || request.restaurantId() <= 0
                || request.items() == null
                || request.items().isEmpty()
                || request.items().size() > 100
                || request.subtotal() == null
                || request.subtotal().signum() < 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid stock reservation");
        String fingerprint = fingerprint(request);
        return retryInsert(
                () -> {
                    try {
                        // Outside the transaction: inside, it would fix the snapshot before the lock
                        var ingredients = portions.ingredientsOf(dishIds(request));
                        return tx.execute(
                                s -> reserveOnce(orderId, request, fingerprint, ingredients));
                    } catch (Rejected rejected) {
                        return tx.execute(
                                s -> {
                                    var old = reservations.findLocked(orderId);
                                    if (old.isPresent()) return replay(old.get(), fingerprint);
                                    var row = new StockReservation();
                                    row.setOrderId(orderId);
                                    row.setRestaurantId(request.restaurantId());
                                    row.setFingerprint(fingerprint);
                                    row.setState("REJECTED");
                                    reservations.saveAndFlush(row);
                                    return result(row);
                                });
                    }
                });
    }

    private static Set<Long> dishIds(Request request) {
        var ids = new TreeSet<Long>();
        for (var item : request.items())
            if (item != null && item.dishId() != null) ids.add(item.dishId());
        return ids;
    }

    private Map<String, Object> reserveOnce(
            Long orderId, Request request, String fingerprint, List<Long> ingredients) {
        var old = reservations.findLocked(orderId);
        if (old.isPresent()) return replay(old.get(), fingerprint);
        var row = new StockReservation();
        row.setOrderId(orderId);
        row.setRestaurantId(request.restaurantId());
        row.setState("RESERVED");
        row.setFingerprint(fingerprint);
        row = reservations.saveAndFlush(row);
        Map<Long, Integer> required = new TreeMap<>();
        for (var item : request.items()) {
            if (item == null
                    || item.dishId() == null
                    || item.dishId() <= 0
                    || item.quantity() == null
                    || item.quantity() < 1
                    || item.quantity() > 100) throw new Rejected();
            required.merge(item.dishId(), item.quantity(), Math::addExact);
        }
        portions.lock(ingredients);
        var locked = dishes.findLockedByIds(required.keySet());
        if (locked.size() != required.size()) throw new Rejected();
        try {
            var quote = quotes.quote(request.restaurantId(), new MenuQuoteRequest(request.items()));
            if (quote.totalAmount().compareTo(request.subtotal()) != 0) throw new Rejected();
        } catch (IdInvalidException invalidQuote) {
            throw new Rejected();
        }
        for (var dish : locked) {
            int amount = required.get(dish.getId());
            if (dish.getAvailabilityQuantity() < amount) throw new Rejected();
            dish.setAvailabilityQuantity(dish.getAvailabilityQuantity() - amount);
        }
        row.setQuantities(required);
        reservations.saveAndFlush(row);
        soldOut.dishesChanged(required.keySet());
        return result(row);
    }

    public Map<String, Object> release(Long orderId) {
        validId(orderId);
        return retryInsert(
                () ->
                        tx.execute(
                                s -> {
                                    var row = reservations.findLocked(orderId).orElse(null);
                                    if (row == null) {
                                        row = new StockReservation();
                                        row.setOrderId(orderId);
                                        row.setState("RELEASED");
                                        row = reservations.saveAndFlush(row);
                                        return releaseResult(
                                                row); // cancellation tombstone before a late
                                        // reserve
                                    }
                                    if ("CONSUMED".equals(row.getState()))
                                        return releaseResult(row);
                                    if ("RESERVED".equals(row.getState())) {
                                        var locked =
                                                dishes.findLockedByIds(
                                                        row.getQuantities().keySet());
                                        if (locked.size() != row.getQuantities().size())
                                            throw new ResponseStatusException(
                                                    HttpStatus.CONFLICT,
                                                    "Reserved dishes require reconciliation");
                                        for (var dish : locked)
                                            dish.setAvailabilityQuantity(
                                                    Math.addExact(
                                                            dish.getAvailabilityQuantity(),
                                                            row.getQuantities().get(dish.getId())));
                                    }
                                    row.setState("RELEASED");
                                    reservations.saveAndFlush(row);
                                    soldOut.dishesChanged(row.getQuantities().keySet());
                                    return releaseResult(row);
                                }));
    }

    public Map<String, Object> consume(Long orderId) {
        validId(orderId);
        return tx.execute(
                s -> {
                    var row =
                            reservations
                                    .findLocked(orderId)
                                    .orElseThrow(
                                            () ->
                                                    new ResponseStatusException(
                                                            HttpStatus.CONFLICT,
                                                            "Stock intent missing"));
                    if ("RESERVED".equals(row.getState())) row.setState("CONSUMED");
                    return result(row);
                });
    }

    private Map<String, Object> replay(StockReservation row, String fingerprint) {
        if (row.getFingerprint() != null && !row.getFingerprint().equals(fingerprint))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order stock payload changed");
        return result(row);
    }

    private Map<String, Object> result(StockReservation row) {
        return Map.of(
                "success",
                Set.of("RESERVED", "CONSUMED").contains(row.getState()),
                "state",
                row.getState());
    }

    private Map<String, Object> releaseResult(StockReservation row) {
        return Map.of("success", "RELEASED".equals(row.getState()), "state", row.getState());
    }

    private Map<String, Object> retryInsert(Supplier<Map<String, Object>> work) {
        for (int i = 0; ; i++)
            try {
                return work.get();
            } catch (DataIntegrityViolationException | PessimisticLockingFailureException race) {
                // Only this idempotent participant retries whole completed/rolled-back SQL
                // transactions. A deadlock is not an out-of-stock decision. No remote side
                // effects occur inside work, and order ID/fingerprint fence every replay.
                if (i >= 2
                        || org.springframework.transaction.support.TransactionSynchronizationManager
                                .isActualTransactionActive()) throw race;
            }
    }

    private String fingerprint(Request request) {
        try {
            List<String> items = new ArrayList<>();
            for (var item : request.items()) {
                if (item == null) throw new Rejected();
                items.add(
                        json.writeValueAsString(
                                Arrays.asList(
                                        item.dishId(),
                                        item.quantity(),
                                        item.menuOptionIds() == null
                                                ? List.of()
                                                : item.menuOptionIds().stream()
                                                        .sorted()
                                                        .toList())));
            }
            Collections.sort(items);
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            json.writeValueAsBytes(
                                                    List.of(
                                                            request.restaurantId(),
                                                            request.subtotal()
                                                                    .stripTrailingZeros()
                                                                    .toPlainString(),
                                                            items))));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid stock payload");
        }
    }

    private void validId(Long id) {
        if (id == null || id <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid order ID required");
    }

    private static class Rejected extends RuntimeException {}
}
