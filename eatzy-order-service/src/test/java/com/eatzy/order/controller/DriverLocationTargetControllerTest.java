package com.eatzy.order.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.dto.OrderActorBatch;
import com.eatzy.order.designpattern.adapter.AuthServiceClient;
import com.eatzy.order.repository.OrderRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.*;

class DriverLocationTargetControllerTest {
    final OrderRepository orders = mock(OrderRepository.class);
    final AuthServiceClient auth = mock(AuthServiceClient.class);
    final DriverLocationTargetController controller =
            new DriverLocationTargetController(orders, auth);

    OrderActorBatch.Driver driver(Long id, Long reservation, boolean active) {
        return new OrderActorBatch.Driver(
                id, null, null, null, null, null, null, reservation, active);
    }

    @BeforeEach
    void fixture() {
        var recipient = mock(OrderRepository.LocationRecipient.class);
        when(recipient.getId()).thenReturn(10L);
        when(recipient.getCustomerId()).thenReturn(1L);
        when(orders.locationRecipient(10L, 2L)).thenReturn(Optional.of(recipient));
        when(auth.orderDisplay(any()))
                .thenAnswer(
                        inv -> {
                            OrderActorBatch.Request r = inv.getArgument(0);
                            return r.driverIds().isEmpty()
                                    ? new OrderActorBatch(
                                            List.of(
                                                    new OrderActorBatch.User(
                                                            1L,
                                                            null,
                                                            "synthetic@example.test",
                                                            null)),
                                            List.of())
                                    : new OrderActorBatch(
                                            List.of(), List.of(driver(2L, 10L, true)));
                        });
    }

    @Test
    void usesOnlyTheCurrentReservationAndExactCustomerIdentity() {
        assertThat(controller.target(2L))
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of("orderId", 10L, "customerEmail", "synthetic@example.test"));
        verify(orders).locationRecipient(10L, 2L);
        verify(orders, never()).findFirstByDriverIdAndOrderStatusIn(any(), any());
        verify(auth, never()).getUserById(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "foreign", "inactive", "unreserved", "duplicate"})
    void invalidDriverCannotSelectAnyCustomer(String kind) {
        List<OrderActorBatch.Driver> drivers =
                switch (kind) {
                    case "missing" -> List.of();
                    case "foreign" -> List.of(driver(99L, 10L, true));
                    case "inactive" -> List.of(driver(2L, 10L, false));
                    case "unreserved" -> List.of(driver(2L, null, true));
                    default -> List.of(driver(2L, 10L, true), driver(2L, 10L, true));
                };
        doReturn(new OrderActorBatch(List.of(), drivers)).when(auth).orderDisplay(any());
        assertThat(controller.target(2L)).isEmpty();
        verifyNoInteractions(orders);
    }

    @Test
    void staleOrUnacceptedReservationHasNoRecipient() {
        when(orders.locationRecipient(10L, 2L)).thenReturn(Optional.empty());
        assertThat(controller.target(2L)).isEmpty();
        verify(auth, times(1)).orderDisplay(any());
    }

    @Test
    void unexpectedCustomerIdentityFailsClosed() {
        doAnswer(
                        inv -> {
                            OrderActorBatch.Request r = inv.getArgument(0);
                            return r.driverIds().isEmpty()
                                    ? new OrderActorBatch(
                                            List.of(
                                                    new OrderActorBatch.User(
                                                            99L,
                                                            null,
                                                            "foreign@example.test",
                                                            null)),
                                            List.of())
                                    : new OrderActorBatch(
                                            List.of(), List.of(driver(2L, 10L, true)));
                        })
                .when(auth)
                .orderDisplay(any());
        assertThatThrownBy(() -> controller.target(2L))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("503");
    }

    @Test
    void upstreamFailureDoesNotExposeItsDetails() {
        doThrow(new IllegalStateException("SYNTHETIC_PRIVATE_DETAIL"))
                .when(auth)
                .orderDisplay(any());
        assertThatThrownBy(() -> controller.target(2L))
                .hasMessageContaining("503")
                .hasMessageNotContaining("SYNTHETIC_PRIVATE_DETAIL");
    }

    @Test
    void invalidDriverIdMakesNoCalls() {
        assertThat(controller.target(0L)).isEmpty();
        verifyNoInteractions(auth, orders);
    }
}
