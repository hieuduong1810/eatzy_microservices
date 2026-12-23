package com.eatzy.interaction.designpattern.event;
import com.eatzy.interaction.service.ScoringEventProcessor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import java.util.Map;
@Service
public class KafkaConsumerService {
    private final ScoringEventProcessor processor;
    public KafkaConsumerService(ScoringEventProcessor processor) { this.processor=processor; }
    @KafkaListener(topics={"order_events_topic","cart_events_topic","search_events_topic","review_score_topic"},groupId="interaction-group")
    public void consume(ConsumerRecord<String,Map<String,Object>> record) {
        // Exceptions reach Kafka's error handler; inbox and increments roll back together.
        processor.process(record);
    }
}
