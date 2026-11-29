package com.eatzy.communication.kafka;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.eatzy.communication.designpattern.adapter.AuthServiceClient;
import com.eatzy.communication.designpattern.factory.*;
import com.eatzy.communication.service.WebSocketService;
import java.util.*;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

class UserNotificationDeliveryTest {
    AuthServiceClient auth = mock(AuthServiceClient.class);
    WebSocketService socket = mock(WebSocketService.class);
    UserEventListener listener = new UserEventListener(socket,
            new NotificationFactory(List.of(new SystemNotificationCreator())), auth);

    ConsumerRecord<String, Object> delivery(Map<String, Object> value) {
        return new ConsumerRecord<>("user-events", 0, 42, "key", value);
    }

    @Test void staleEventEmailIsResolvedFromItsStableUserId() {
        when(auth.getUserById(7L)).thenReturn(Map.of("id", 7L, "email", "current@example.test"));
        listener.handleUserEvents(delivery(Map.of("userId", 7, "isActive", false, "email", "reused@example.test")));
        var notification = org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(socket).pushNotification(notification.capture(), eq("kafka:user-events:0:42"), eq(7L));
        assertThat(notification.getValue().getRecipientEmail()).isEqualTo("current@example.test");
    }

    @Test void missingDeletedAccountRetriesWithoutSendingToItsOldEmail() {
        assertThatThrownBy(() -> listener.handleUserEvents(delivery(
                Map.of("userId", 7, "isActive", false, "email", "reused@example.test"))))
                .hasMessageContaining("retried");
        verifyNoInteractions(socket);
    }

    @Test void fractionalUserIdCannotBeTruncatedIntoAnotherAccount() {
        assertThatThrownBy(() -> listener.handleUserEvents(delivery(
                Map.of("userId", 7.5, "isActive", false, "email", "reused@example.test"))))
                .hasMessageContaining("retried");
        verifyNoInteractions(auth, socket);
    }

    @Test void mismatchedLookupIdentityCannotReceiveTheEvent() {
        when(auth.getUserById(7L)).thenReturn(Map.of("id", 8L, "email", "other@example.test"));
        assertThatThrownBy(() -> listener.handleUserEvents(delivery(Map.of("userId", 7, "isActive", false))))
                .hasMessageContaining("retried");
        verifyNoInteractions(socket);
    }
}
