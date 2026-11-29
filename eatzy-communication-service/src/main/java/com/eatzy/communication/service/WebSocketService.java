package com.eatzy.communication.service;
import com.eatzy.communication.designpattern.factory.Notification;
import org.springframework.stereotype.Service;
@Service
public class WebSocketService {
    private final RedisSocketFanout fanout;
    private final NotificationInbox inbox;
    public WebSocketService(RedisSocketFanout fanout, NotificationInbox inbox){this.fanout=fanout;this.inbox=inbox;}
    public void pushNotification(Notification notification, String deliveryKey, long recipientId) {
        notification.setNotificationId(inbox.append(deliveryKey, recipientId, notification));
        fanout.publish(notification.getRecipientEmail(), notification.getDestination(), notification, recipientId);
    }
    public void pushNotification(Notification notification) {
        if(notification==null)throw new IllegalArgumentException("Notification required");
        fanout.publish(notification.getRecipientEmail(),notification.getDestination(),notification);
    }
    public void sendToUser(String email,String destination,Object payload){fanout.publish(email,destination,payload);}
}
