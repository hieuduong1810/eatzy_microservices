package com.eatzy.communication.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.email.Email;
import com.eatzy.communication.designpattern.adapter.AuthServiceClient;
import com.eatzy.communication.designpattern.factory.NotificationFactory;
import com.eatzy.communication.service.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class RestaurantApprovalDeliveryTest {
    AuthServiceClient auth = mock(AuthServiceClient.class);
    EmailSenderService mail = mock(EmailSenderService.class);
    RestaurantEventListener listener =
            new RestaurantEventListener(
                    mail, mock(WebSocketService.class), mock(NotificationFactory.class), auth);

    Map<String, Object> event() {
        return Map.of(
                "restaurantId",
                10,
                "restaurantName",
                "Synthetic test",
                "ownerId",
                7,
                "ownerEmail",
                "spoofed@invalid.test");
    }

    @Test
    void recipientIsResolvedByOwnerIdInsteadOfTrustingEventEmail() {
        when(auth.getUserById(7L)).thenReturn(Map.of("email", "owner@invalid.test"));
        listener.handleRestaurantEvents(event());
        var captured = org.mockito.ArgumentCaptor.forClass(Email.class);
        verify(mail).send(captured.capture());
        assertThat(captured.getValue().getTo()).isEqualTo("owner@invalid.test");
    }

    @Test
    void mailFailureEscapesListenerSoKafkaCanRetryOrRecoverToDlt() {
        when(auth.getUserById(7L)).thenReturn(Map.of("email", "owner@invalid.test"));
        doThrow(new IllegalStateException("synthetic SMTP failure")).when(mail).send(any());
        assertThatThrownBy(() -> listener.handleRestaurantEvents(event()))
                .hasMessageContaining("retried");
    }

    @Test
    void missingHistoricalOwnerIsNotSentToPlaceholder() {
        assertThatThrownBy(
                        () ->
                                listener.handleRestaurantEvents(
                                        Map.of(
                                                "restaurantId",
                                                10,
                                                "ownerEmail",
                                                "owner-7@placeholder.com")))
                .hasMessageContaining("retried");
        verifyNoInteractions(mail);
    }
}
