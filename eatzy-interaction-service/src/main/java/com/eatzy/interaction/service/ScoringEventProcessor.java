package com.eatzy.interaction.service;

import com.eatzy.interaction.domain.ScoringInbox;
import com.eatzy.interaction.dto.request.ScoringEventDTO;
import com.eatzy.interaction.repository.ScoringInboxRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class ScoringEventProcessor {
    private final ScoringInboxRepository inbox;
    private final UserScoringService scoring;
    public ScoringEventProcessor(ScoringInboxRepository inbox,UserScoringService scoring) { this.inbox=inbox;this.scoring=scoring; }
    @Transactional
    public void process(ConsumerRecord<String,Map<String,Object>> record) {
        Map<String,Object> event=record.value();
        if(event==null) throw new IllegalArgumentException("Missing scoring event");
        var header=record.headers().lastHeader("event-id");
        String eventId=header!=null?new String(header.value(),StandardCharsets.UTF_8):Objects.toString(event.get("eventId"),record.partition()+":"+record.offset());
        String key;
        try { key=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((record.topic()+":"+eventId).getBytes(StandardCharsets.UTF_8))); }
        catch(Exception e) { throw new IllegalStateException(e); }
        if(inbox.existsById(key))return;
        inbox.saveAndFlush(new ScoringInbox(key));
        Long user=number(event.get("userId")),restaurant=number(event.get("restaurantId"));
        if(user==null || user<=0 || restaurant==null || restaurant<=0)throw new IllegalArgumentException("Invalid scoring actor or restaurant");
        List<Long> types=new ArrayList<>();
        if(event.get("restaurantTypeIds") instanceof List<?> raw) {
            if(raw.size()>100)throw new IllegalArgumentException("Scoring type list is too large");
            for(Object type:raw) { Long id=number(type);if(id==null || id<=0)throw new IllegalArgumentException("Invalid restaurant type");types.add(id); }
        }
        ScoringEventDTO dto=new ScoringEventDTO(user,restaurant,types);
        String action=Objects.toString(event.get("action"),"");
        switch(record.topic()) {
            case "order_events_topic" -> { if(!"PLACED".equals(action))bad();scoring.trackPlaceOrder(dto); }
            case "cart_events_topic" -> { if(!"ITEM_ADDED".equals(action))bad();scoring.trackAddToCart(dto); }
            case "review_score_topic" -> {
                if(!"RATED".equals(action))bad();Long rating=number(event.get("rating"));
                if(rating==null || rating<1 || rating>5)bad();scoring.trackRating(dto,rating.intValue());
            }
            case "search_events_topic" -> {
                switch(action) {
                    case "RESTAURANT_CLICKED" -> scoring.trackSearchRestaurantByNameAndClick(dto);
                    case "DISH_CLICKED" -> scoring.trackSearchDishAndClick(dto);
                    case "RESTAURANT_VIEWED" -> scoring.trackViewRestaurantDetails(dto);
                    default -> bad();
                }
            }
            default -> bad();
        }
    }
    private static Long number(Object value) {
        if(value==null)return null;
        try { return new java.math.BigDecimal(value.toString()).longValueExact(); }
        catch(ArithmeticException|NumberFormatException e) { throw new IllegalArgumentException("Scoring ID must be an integer"); }
    }
    private static void bad() { throw new IllegalArgumentException("Unsupported scoring event"); }
}
