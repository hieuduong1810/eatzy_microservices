package com.eatzy.auth.kafka;

import com.eatzy.common.event.DriverOnlineEvent;
import com.eatzy.common.event.UserStatusChangedEvent;
import com.eatzy.auth.kafka.DurableEvents;
import org.springframework.stereotype.Service;

@Service
public class AuthMessagePublisher {

    private final DurableEvents kafkaTemplate;
    private static final String USER_EVENTS_TOPIC = "user-events";
    private static final String DRIVER_EVENTS_TOPIC = "driver-events";

    public AuthMessagePublisher(DurableEvents kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publishUserStatusChangedEvent(UserStatusChangedEvent event) {
        kafkaTemplate.append(USER_EVENTS_TOPIC, event.getUserId().toString(), event);
    }

    /**
     * Publish event when driver goes online.
     * Order service will consume this to assign waiting orders.
     * Matches eatzy_backend: goOnline triggers search for unassigned PREPARING orders.
     */
    public void publishDriverOnlineEvent(DriverOnlineEvent event) {
        kafkaTemplate.append(DRIVER_EVENTS_TOPIC, event.getDriverId().toString(), event);
    }
}
