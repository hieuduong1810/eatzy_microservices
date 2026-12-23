package com.eatzy.communication.config;

import com.eatzy.communication.designpattern.adapter.OrderServiceClient;
import org.springframework.messaging.*;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

@Component
public class WebSocketAuthChannelInterceptor implements ChannelInterceptor {
    private static final Set<String> USER_QUEUES=Set.of("/user/queue/orders","/user/queue/system","/user/queue/driver-location");
    private static final Pattern CHAT=Pattern.compile("^/user/queue/chat/order/([1-9][0-9]{0,18})(/typing)?$");
    private static final Pattern COMMAND=Pattern.compile("^/app/(chat|typing)/([1-9][0-9]{0,18})$");
    private final JwtDecoder decoder;
    private final WebSocketSessionRegistry sessions;
    private final OrderServiceClient orders;
    public WebSocketAuthChannelInterceptor(JwtDecoder decoder,WebSocketSessionRegistry sessions,OrderServiceClient orders) {
        this.decoder=decoder;this.sessions=sessions;this.orders=orders;
    }
    @Override public Message<?> preSend(Message<?> message,MessageChannel channel) {
        StompHeaderAccessor a=MessageHeaderAccessor.getAccessor(message,StompHeaderAccessor.class);
        if(a==null || a.getCommand()==null)return message;
        String id=a.getSessionId();
        if(a.getCommand()==StompCommand.DISCONNECT){sessions.removed(id);return message;}
        try {
            if(a.getCommand()==StompCommand.CONNECT || a.getCommand()==StompCommand.STOMP) {
                String header=a.getFirstNativeHeader("Authorization");
                String token=header!=null && header.startsWith("Bearer ")?header.substring(7):a.getFirstNativeHeader("token");
                if(token==null || token.length()>16384)throw new MessagingException("Access token required");
                var session=sessions.authenticate(id,decoder.decode(token));
                a.setUser(new UsernamePasswordAuthenticationToken(session.email,null,
                        session.authorities.stream().map(SimpleGrantedAuthority::new).toList()));
                return message;
            }
            var session=sessions.require(id);session.received(Instant.now());
            if(a.getUser()==null || !session.email.equals(a.getUser().getName()))throw new MessagingException("Session identity mismatch");
            if(message.getPayload() instanceof byte[] bytes && bytes.length>8192)throw new MessagingException("Socket payload exceeds limit");
            switch(a.getCommand()) {
                case SUBSCRIBE -> {
                    String dest=Objects.toString(a.getDestination(),"");
                    var match=CHAT.matcher(dest);
                    if(match.matches())participant(Long.parseLong(match.group(1)),session);
                    else if(!USER_QUEUES.contains(dest))throw new MessagingException("Subscription destination is not allowed");
                    String sub=a.getSubscriptionId();
                    if(sub==null || sub.length()>100 || session.subscriptions.size()>=64)throw new MessagingException("Subscription limit exceeded");
                    session.subscriptions.put(sub,dest);
                }
                case UNSUBSCRIBE -> {if(a.getSubscriptionId()!=null)session.subscriptions.remove(a.getSubscriptionId());}
                case SEND -> {
                    String dest=Objects.toString(a.getDestination(),"");var match=COMMAND.matcher(dest);
                    if(match.matches())participant(Long.parseLong(match.group(2)),session);
                    else if(!"/app/driver/location".equals(dest) || !session.authorities.contains("ROLE_DRIVER"))
                        throw new MessagingException("Send destination is not allowed");
                }
                default -> throw new MessagingException("Unsupported STOMP command");
            }
            return message;
        } catch(RuntimeException rejected) {sessions.close(id);throw new MessagingException("Socket request is not authorized");}
    }
    private void participant(Long id,WebSocketSessionRegistry.Session session) {
        Map<String,Object> order=orders.getOrderById(id);
        if(order==null || !same(order.get("customer"),session) && !same(order.get("driver"),session))
            throw new MessagingException("Order participant required");
    }
    private boolean same(Object value,WebSocketSessionRegistry.Session session) {
        return value instanceof Map<?,?> user && session.userId.toString().equals(Objects.toString(user.get("id"),""))
                && session.email.equals(user.get("email"));
    }
    public Message<?> outbound(Message<?> message) {
        String id=SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        if(id==null)return message;
        try {
            var session = sessions.require(id);
            Object recipient = message.getHeaders().get(com.eatzy.communication.service.RedisSocketFanout.RECIPIENT_ID_HEADER);
            // A reused email can route to a different current account. Drop that message, keep its session.
            if (recipient != null && (!(recipient instanceof Long expected) || !session.userId.equals(expected))) return null;
            return message;
        } catch(RuntimeException denied){sessions.close(id);return null;}
    }
}
