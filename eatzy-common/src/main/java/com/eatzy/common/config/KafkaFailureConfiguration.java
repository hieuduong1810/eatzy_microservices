package com.eatzy.common.config;

import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.*;
import org.springframework.util.backoff.FixedBackOff;

/** A recovered record is acknowledged only after the broker accepts its DLT copy. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(KafkaTemplate.class)
public class KafkaFailureConfiguration {
    /** Deserialization failures carry raw bytes; DLT must preserve them, not JSON/base64 encode them. */
    public static org.apache.kafka.common.serialization.Serializer<Object> valueSerializer() {
        var delegates = new java.util.LinkedHashMap<Class<?>, org.apache.kafka.common.serialization.Serializer<?>>();
        delegates.put(byte[].class, new org.apache.kafka.common.serialization.ByteArraySerializer());
        delegates.put(Object.class, new org.springframework.kafka.support.serializer.JsonSerializer<>());
        return new org.springframework.kafka.support.serializer.DelegatingByTypeSerializer(delegates, true);
    }

    @Bean
    @SuppressWarnings({"rawtypes", "unchecked"})
    public org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer eatzyKafkaValueSerializer() {
        return factory -> ((org.springframework.kafka.core.DefaultKafkaProducerFactory) factory)
                .setValueSerializerSupplier(KafkaFailureConfiguration::valueSerializer);
    }

    @Bean(name = "eatzyKafkaErrorHandler")
    @ConditionalOnMissingBean(CommonErrorHandler.class)
    public CommonErrorHandler monitoredKafkaErrorHandler(KafkaTemplate<String, Object> kafka,
            org.springframework.beans.factory.ObjectProvider<io.micrometer.core.instrument.MeterRegistry> metrics) {
        return eatzyKafkaErrorHandler(kafka, metrics.getIfAvailable());
    }

    public CommonErrorHandler eatzyKafkaErrorHandler(KafkaTemplate<String, Object> kafka) {
        return eatzyKafkaErrorHandler(kafka, null);
    }

    public CommonErrorHandler eatzyKafkaErrorHandler(KafkaTemplate<String, Object> kafka,
            io.micrometer.core.instrument.MeterRegistry metrics) {
        var recoverer =
                new DeadLetterPublishingRecoverer(
                        kafka, (record, error) -> new TopicPartition(record.topic() + ".DLT", -1));
        recoverer.setFailIfSendResultIsError(true);
        var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 4L));
        if (metrics != null) handler.setRetryListeners(new RetryListener() {
            @Override public void failedDelivery(org.apache.kafka.clients.consumer.ConsumerRecord<?, ?> record,
                    Exception failure, int deliveryAttempt) {
                metrics.counter("eatzy.kafka.delivery.failures", "topic", record.topic()).increment();
            }
            @Override public void recovered(org.apache.kafka.clients.consumer.ConsumerRecord<?, ?> record, Exception failure) {
                // Called only after the recoverer confirms its DLT send; no payload/identity labels.
                metrics.counter("eatzy.kafka.dlt.published", "topic", record.topic()).increment();
            }
            @Override public void recoveryFailed(org.apache.kafka.clients.consumer.ConsumerRecord<?, ?> record,
                    Exception original, Exception failure) {
                metrics.counter("eatzy.kafka.dlt.failures", "topic", record.topic()).increment();
            }
        });
        return handler;
    }
}
