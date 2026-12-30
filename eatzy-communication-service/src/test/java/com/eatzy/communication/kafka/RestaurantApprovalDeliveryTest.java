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
    WebSocketService socket = mock(WebSocketService.class);
    RestaurantEventListener listener =
            new RestaurantEventListener(
                    mail, socket, mock(NotificationFactory.class), auth,
                    mock(com.eatzy.communication.push.PushService.class));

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

    org.apache.kafka.clients.consumer.ConsumerRecord<String, Object> delivery(Object event) {
        return new org.apache.kafka.clients.consumer.ConsumerRecord<>("restaurant-events", 0, 42, "key", event);
    }

    @Test
    void recipientIsResolvedByOwnerIdInsteadOfTrustingEventEmail() {
        when(auth.getUserById(7L)).thenReturn(Map.of("id", 7L, "email", "owner@invalid.test"));
        listener.handleRestaurantEvents(delivery(event()));
        var captured = org.mockito.ArgumentCaptor.forClass(Email.class);
        verify(mail).send(captured.capture());
        assertThat(captured.getValue().getTo()).isEqualTo("owner@invalid.test");
    }

    @Test
    void refusalTellsTheOwnerWhy() {
        when(auth.getUserById(7L)).thenReturn(Map.of("id", 7L, "email", "owner@invalid.test"));
        var refused = new HashMap<String, Object>(event());
        refused.put("rejectionReason", "The photo is <blurred>");
        listener.handleRestaurantEvents(delivery(refused));
        var captured = org.mockito.ArgumentCaptor.forClass(Email.class);
        verify(mail).send(captured.capture());
        assertThat(captured.getValue().getSubject()).contains("needs a change");
        assertThat(captured.getValue().getHtmlBody()).contains("The photo is &lt;blurred&gt;");
    }

    @Test
    void mailFailureEscapesListenerSoKafkaCanRetryOrRecoverToDlt() {
        when(auth.getUserById(7L)).thenReturn(Map.of("id", 7L, "email", "owner@invalid.test"));
        doThrow(new IllegalStateException("synthetic SMTP failure")).when(mail).send(any());
        assertThatThrownBy(() -> listener.handleRestaurantEvents(delivery(event())))
                .hasMessageContaining("retried");
        var deliveryOrder = inOrder(socket, mail);
        deliveryOrder.verify(socket).pushNotification(any(), eq("kafka:restaurant-events:0:42"), eq(7L));
        deliveryOrder.verify(mail).send(any());
    }

    @Test
    void missingHistoricalOwnerIsNotSentToPlaceholder() {
        assertThatThrownBy(
                        () ->
                                listener.handleRestaurantEvents(
                                        delivery(Map.of(
                                                "restaurantId",
                                                10,
                                                "ownerEmail",
                                                "owner-7@placeholder.com"))))
                .hasMessageContaining("retried");
        verifyNoInteractions(mail);
    }

    @Test
    void fractionalOwnerIdIsNotTruncatedIntoAnotherAccount() {
        var invalid = new HashMap<String, Object>(event());
        invalid.put("ownerId", 7.5);
        assertThatThrownBy(() -> listener.handleRestaurantEvents(delivery(invalid)))
                .hasMessageContaining("retried");
        verifyNoInteractions(auth, mail, socket);
    }
}
