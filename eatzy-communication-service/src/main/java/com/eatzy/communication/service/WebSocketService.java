package com.eatzy.communication.service;
import com.eatzy.communication.designpattern.factory.Notification;
import org.springframework.stereotype.Service;
@Service
public class WebSocketService {
    private final RedisSocketFanout fanout;
    public WebSocketService(RedisSocketFanout fanout){this.fanout=fanout;}
    public void pushNotification(Notification notification) {
        if(notification==null)throw new IllegalArgumentException("Notification required");
        fanout.publish(notification.getRecipientEmail(),notification.getDestination(),notification);
    }
    public void sendToUser(String email,String destination,Object payload){fanout.publish(email,destination,payload);}
}
