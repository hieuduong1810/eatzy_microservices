package com.eatzy.communication.kafka;

import com.eatzy.common.security.StoreRole;
import com.eatzy.common.dto.StoreMember;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.eatzy.communication.designpattern.adapter.*;
import com.eatzy.communication.designpattern.factory.*;
import com.eatzy.communication.service.*;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

class OrderNotificationDeliveryTest {
    AuthServiceClient auth = mock(AuthServiceClient.class);
    RestaurantServiceClient restaurants = mock(RestaurantServiceClient.class);
    WebSocketService socket = mock(WebSocketService.class);
    com.eatzy.communication.push.PushService push = mock(com.eatzy.communication.push.PushService.class);
    OrderEventListener listener = new OrderEventListener(socket, auth, restaurants,
            mock(RedisChatService.class), new NotificationFactory(List.of(new OrderNotificationCreator())), push);
    ConsumerRecord<String, Object> delivery() {
        return new ConsumerRecord<>("order-events", 0, 42, "order:1", Map.of(
                "orderId", 1, "customerId", 10, "restaurantId", 20, "driverId", 30, "newStatus", "DRIVER_ASSIGNED"));
    }
    @Test
    void everyRecipientReceivesTheSameStableDeliveryKey() {
        when(auth.getUserById(10L)).thenReturn(Map.of("id", 10L, "email", "customer@example.test"));
        when(auth.getUserById(30L)).thenReturn(Map.of("id", 30L, "email", "driver@example.test"));
        when(auth.getUserById(40L)).thenReturn(Map.of("id", 40L, "email", "owner@example.test"));
        when(restaurants.getRestaurantById(20L)).thenReturn(Map.of("ownerId", 40));
        listener.handleOrderEvents(delivery());
        var notifications = org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(socket, times(3)).pushNotification(notifications.capture(), eq("kafka:order-events:0:42"), anyLong());
        assertThat(notifications.getAllValues()).extracting(Notification::getRecipientEmail)
                .containsExactlyInAnyOrder("customer@example.test", "driver@example.test", "owner@example.test");
    }
    @Test
    void missingOwnerRetriesWithoutDroppingKnownCustomerAndDriverNotifications() {
        when(auth.getUserById(10L)).thenReturn(Map.of("id", 10L, "email", "customer@example.test"));
        when(auth.getUserById(30L)).thenReturn(Map.of("id", 30L, "email", "driver@example.test"));
        when(restaurants.getRestaurantById(20L)).thenReturn(Map.of());
        assertThatThrownBy(() -> listener.handleOrderEvents(delivery())).hasMessageContaining("retried");
        var notifications = org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(socket, times(2)).pushNotification(notifications.capture(), eq("kafka:order-events:0:42"), anyLong());
        assertThat(notifications.getAllValues()).extracting(Notification::getRecipientEmail)
                .containsExactlyInAnyOrder("customer@example.test", "driver@example.test");
    }
    @Test
    void fractionalIdentityIsNotTruncatedAndRoutedToAnotherUser() {
        var malformed = new ConsumerRecord<String, Object>("order-events", 0, 42, "key", Map.of(
                "orderId", 1, "customerId", 10.5, "restaurantId", 20, "newStatus", "READY"));
        assertThatThrownBy(() -> listener.handleOrderEvents(malformed)).hasMessageContaining("retried");
        verifyNoInteractions(auth, socket, restaurants);
    }
    @Test
    void createdEventUsesItsActualOrderStatusField() {
        when(auth.getUserById(10L)).thenReturn(Map.of("id", 10L, "email", "customer@example.test"));
        when(auth.getUserById(40L)).thenReturn(Map.of("id", 40L, "email", "owner@example.test"));
        when(restaurants.getRestaurantById(20L)).thenReturn(Map.of("ownerId", 40));
        var created = new com.eatzy.common.event.OrderCreatedEvent(1L, 10L, 20L, java.math.BigDecimal.TEN, "PENDING");
        listener.handleOrderEvents(new ConsumerRecord<>("order-events", 0, 42, "key", created));
        var notifications = org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(socket, times(2)).pushNotification(notifications.capture(), eq("kafka:order-events:0:42"), anyLong());
        assertThat(notifications.getAllValues()).allSatisfy(notification ->
                assertThat(((OrderNotification) notification).getOrderStatus()).isEqualTo("PENDING"));
    }
    @Test
    void explicitDeliveredEventWithoutStatusFieldUsesDeliveredStatus() {
        when(auth.getUserById(10L)).thenReturn(Map.of("id", 10L, "email", "customer@example.test"));
        when(auth.getUserById(40L)).thenReturn(Map.of("id", 40L, "email", "owner@example.test"));
        when(restaurants.getRestaurantById(20L)).thenReturn(Map.of("ownerId", 40));
        var delivered = new com.eatzy.common.event.OrderDeliveredEvent();
        delivered.setOrderId(1L); delivered.setCustomerId(10L); delivered.setRestaurantId(20L);
        listener.handleOrderEvents(new ConsumerRecord<>("order-events", 0, 42, "key", delivered));
        var notifications = org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(socket, times(2)).pushNotification(notifications.capture(), eq("kafka:order-events:0:42"), anyLong());
        assertThat(notifications.getAllValues()).allSatisfy(notification ->
                assertThat(((OrderNotification) notification).getOrderStatus()).isEqualTo("DELIVERED"));
    }
    @Test
    void aPhoneHearsOfTheOrderInTheWordsOfItsApp() {
        when(auth.getUserById(10L)).thenReturn(Map.of("id", 10L, "email", "customer@example.test"));
        when(auth.getUserById(30L)).thenReturn(Map.of("id", 30L, "email", "driver@example.test", "name", "An"));
        when(auth.getUserById(40L)).thenReturn(Map.of("id", 40L, "email", "owner@example.test"));
        when(restaurants.getRestaurantById(20L)).thenReturn(Map.of("ownerId", 40, "name", "Phở Lý"));
        listener.handleOrderEvents(new ConsumerRecord<>("order-events", 0, 42, "order:1", Map.of("orderId", 1, "customerId", 10,
                "restaurantId", 20, "driverId", 30, "previousStatus", "PREPARING", "newStatus", "DRIVER_ASSIGNED", "action", "ACCEPT_DRIVER")));
        var news = org.mockito.ArgumentCaptor.forClass(com.eatzy.communication.push.PushNews.class);
        verify(push).tell(eq(10L), eq("kafka:order-events:0:42"), news.capture());
        assertThat(news.getValue().title()).isEqualTo("Driver found");
        assertThat(news.getValue().body()).isEqualTo("An is on the way to Phở Lý.");
        assertThat(news.getValue().url()).isEqualTo("eatzy-customer://home?order=1");
        verify(push).tell(eq(40L), anyString(), argThat(told -> told.title().equals("Driver found for order #1")));
        verify(push).tell(30L, "kafka:order-events:0:42", null);
    }
    @Test
    void sameAccountInMultipleOrderRolesReceivesOnlyOneNotification() {
        when(auth.getUserById(10L)).thenReturn(Map.of("id", 10L, "email", "same@example.test"));
        when(restaurants.getRestaurantById(20L)).thenReturn(Map.of("ownerId", 10));
        listener.handleOrderEvents(new ConsumerRecord<>("order-events", 0, 42, "key", Map.of(
                "orderId", 1, "customerId", 10, "restaurantId", 20, "driverId", 10, "newStatus", "READY")));
        verify(socket).pushNotification(any(Notification.class), eq("kafka:order-events:0:42"), eq(10L));
        verifyNoMoreInteractions(socket);
    }

    private void store(String previous, String status) {
        for (long id : new long[] {10, 40, 50, 60})
            when(auth.getUserById(id)).thenReturn(Map.of("id", id, "email", id + "@example.test"));
        when(restaurants.getRestaurantById(20L)).thenReturn(Map.of("ownerId", 40, "name", "Phở Lý"));
        when(restaurants.getTeam(20L)).thenReturn(java.util.List.of(new StoreMember(40L, StoreRole.OWNER),
                new StoreMember(50L, StoreRole.CASHIER), new StoreMember(60L, StoreRole.KITCHEN)));
        var event = new java.util.HashMap<String, Object>(Map.of("orderId", 1, "customerId", 10, "restaurantId", 20, "newStatus", status));
        if (previous != null) event.put("previousStatus", previous);
        listener.handleOrderEvents(new ConsumerRecord<>("order-events", 0, 42, "order:1", event));
    }
    @Test
    void everybodyAtTheStoreSeesTheOrderButOnlyThoseWhoConfirmItAreRung() {
        store(null, "PENDING");
        for (long id : new long[] {40, 50, 60})
            verify(socket, times(1)).pushNotification(any(Notification.class), eq("kafka:order-events:0:42"), eq(id));
        verify(push).tell(eq(40L), anyString(), argThat(told -> told != null && told.title().equals("New order #1")));
        verify(push).tell(eq(50L), anyString(), argThat(told -> told != null && told.title().equals("New order #1")));
        verify(push).tell(60L, "kafka:order-events:0:42", null);
    }
    @Test
    void theKitchenIsRungOnceTheOrderIsToBeCooked() {
        store("PENDING", "PREPARING");
        verify(push).tell(eq(60L), anyString(), argThat(told -> told != null && told.title().equals("Order #1 to cook")));
        verify(push).tell(50L, "kafka:order-events:0:42", null);
    }
    @Test
    void unknownStaffAreAskedForAgainWithoutLosingTheOwner() {
        when(auth.getUserById(10L)).thenReturn(Map.of("id", 10L, "email", "customer@example.test"));
        when(auth.getUserById(40L)).thenReturn(Map.of("id", 40L, "email", "owner@example.test"));
        when(restaurants.getRestaurantById(20L)).thenReturn(Map.of("ownerId", 40));
        when(restaurants.getTeam(20L)).thenThrow(new IllegalStateException("unavailable"));
        assertThatThrownBy(() -> listener.handleOrderEvents(new ConsumerRecord<>("order-events", 0, 42, "order:1",
                Map.of("orderId", 1, "customerId", 10, "restaurantId", 20, "newStatus", "PENDING")))).hasMessageContaining("retried");
        verify(socket).pushNotification(any(Notification.class), eq("kafka:order-events:0:42"), eq(40L));
    }
}
