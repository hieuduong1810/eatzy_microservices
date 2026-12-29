package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.restaurant.domain.StockReservation;
import com.eatzy.restaurant.dto.req.MenuQuoteRequest;
import com.eatzy.restaurant.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.*;
import org.springframework.transaction.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;

class StockReservationRetryTest {
    final StockReservationRepository rows = mock(StockReservationRepository.class);
    final DishRepository dishes = mock(DishRepository.class);
    final MenuQuoteService quotes = mock(MenuQuoteService.class);
    final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    final List<TransactionStatus> transactions = new ArrayList<>();
    final StockReservationService service =
            new StockReservationService(
                    rows,
                    dishes,
                    quotes,
                    mock(com.eatzy.restaurant.ops.service.CookablePortions.class),
                    mock(com.eatzy.restaurant.ops.service.SoldOutLog.class),
                    new ObjectMapper(),
                    manager);

    StockReservationRetryTest() {
        when(manager.getTransaction(any()))
                .thenAnswer(
                        call -> {
                            var status = mock(TransactionStatus.class);
                            transactions.add(status);
                            return status;
                        });
    }

    StockReservation row(String state) {
        var r = new StockReservation();
        r.setOrderId(1L);
        r.setState(state);
        return r;
    }

    StockReservationService.Request request() {
        return new StockReservationService.Request(
                1L, List.of(new MenuQuoteRequest.Item(1L, 1, List.of())), BigDecimal.TEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"deadlock", "pessimistic", "integrity"})
    void transientConflictRetriesInANewTransactionBeforeReplaying(String kind) {
        RuntimeException failure =
                switch (kind) {
                    case "deadlock" -> new CannotAcquireLockException("synthetic deadlock");
                    case "pessimistic" -> new PessimisticLockingFailureException(
                            "synthetic contention");
                    default -> new DataIntegrityViolationException("synthetic insert race");
                };
        when(rows.findLocked(1L)).thenThrow(failure).thenReturn(Optional.of(row("RESERVED")));
        assertThat(service.reserve(1L, request()).get("success")).isEqualTo(true);
        assertThat(transactions).hasSize(2);
        assertThat(transactions.get(0)).isNotSameAs(transactions.get(1));
        var order = inOrder(manager);
        order.verify(manager).getTransaction(any());
        order.verify(manager).rollback(transactions.get(0));
        order.verify(manager).getTransaction(any());
        order.verify(manager).commit(transactions.get(1));
        verifyNoInteractions(dishes, quotes);
    }

    @Test
    void persistentContentionStopsAfterThreeAttemptsWithoutReturningAFalseStockDecision() {
        var failure = new CannotAcquireLockException("synthetic persistent contention");
        when(rows.findLocked(1L)).thenThrow(failure);
        assertThatThrownBy(() -> service.reserve(1L, request())).isSameAs(failure);
        assertThat(transactions).hasSize(3);
        verify(manager, times(3)).rollback(any());
        verify(manager, never()).commit(any());
        verifyNoInteractions(dishes, quotes);
    }

    @Test
    void anAmbientTransactionIsNotReplayedAfterAConflict() {
        when(rows.findLocked(1L)).thenThrow(new CannotAcquireLockException("synthetic deadlock"));
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setActualTransactionActive(true);
        try {
            assertThatThrownBy(() -> service.reserve(1L, request()))
                    .isInstanceOf(CannotAcquireLockException.class);
            assertThat(transactions).hasSize(1);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .setActualTransactionActive(false);
        }
    }

    @Test
    void changedPayloadConflictIsNotRetried() {
        var r = row("RESERVED");
        r.setFingerprint("different-payload");
        when(rows.findLocked(1L)).thenReturn(Optional.of(r));
        assertThatThrownBy(() -> service.reserve(1L, request()))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(transactions).hasSize(1);
        verify(manager).rollback(transactions.get(0));
    }

    @Test
    void unrelatedFailureIsNotRetried() {
        when(rows.findLocked(1L)).thenThrow(new IllegalStateException("synthetic bug"));
        assertThatThrownBy(() -> service.reserve(1L, request()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(transactions).hasSize(1);
        verify(manager).rollback(transactions.get(0));
    }

    @Test
    void releaseAlsoReplaysOnlyAfterRollingBackTheFailedAttempt() {
        when(rows.findLocked(1L))
                .thenThrow(new CannotAcquireLockException("synthetic deadlock"))
                .thenReturn(Optional.of(row("RELEASED")));
        assertThat(service.release(1L).get("success")).isEqualTo(true);
        assertThat(transactions).hasSize(2);
        verify(manager).rollback(transactions.get(0));
        verify(manager).commit(transactions.get(1));
    }
}
