package com.eatzy.eatzyconfigserver;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.config.server.environment.EnvironmentRepository;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;

import java.util.Map;

/** Exercises the real Config Server merge, including services without their own Redis block. */
@SpringBootTest(
        properties = {"eureka.client.enabled=false", "logging.config=classpath:logback-test.xml"})
class SharedRedisConfigurationTest {
    @Autowired EnvironmentRepository repository;

    @ParameterizedTest
    @ValueSource(strings = {"restaurant", "order", "payment", "communication", "interaction"})
    void kafkaConsumersContainDeserializationFailuresAndRestrictEventTypes(String service) {
        var configuration = repository.findOne("eatzy-" + service + "-service", "default", null);
        var properties = new java.util.LinkedHashMap<String, Object>();
        var ordered = new java.util.ArrayList<>(configuration.getPropertySources());
        java.util.Collections.reverse(ordered);
        ordered.forEach(source -> source.getSource().forEach((key, value) -> properties.put(key.toString(), value)));
        assertThat(properties.get("spring.kafka.consumer.value-deserializer"))
                .isEqualTo("org.springframework.kafka.support.serializer.ErrorHandlingDeserializer");
        assertThat(properties.get("spring.kafka.consumer.properties.spring.deserializer.value.delegate.class"))
                .isEqualTo("org.springframework.kafka.support.serializer.JsonDeserializer");
        assertThat(properties.get("spring.kafka.consumer.properties.spring.json.trusted.packages").toString())
                .doesNotContain("*").contains("com.eatzy.common.event");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "auth",
                "restaurant",
                "order",
                "cart",
                "payment",
                "communication",
                "interaction",
                "system-config"
            })
    void deploymentRedisAddressResolvesForEveryDatabaseService(String service) {
        var configuration = repository.findOne("eatzy-" + service + "-service", "default", null);
        var sources = new MutablePropertySources();
        sources.addLast(
                new MapPropertySource(
                        "synthetic-deployment",
                        Map.of(
                                "REDIS_HOST",
                                "synthetic-redis",
                                "REDIS_PORT",
                                "16379",
                                "REDIS_PASSWORD",
                                "synthetic-only")));
        int index = 0;
        for (var source : configuration.getPropertySources()) {
            var properties = new java.util.LinkedHashMap<String, Object>();
            source.getSource().forEach((key, value) -> properties.put(key.toString(), value));
            sources.addLast(new MapPropertySource("config-" + index++, properties));
        }
        var resolver = new PropertySourcesPropertyResolver(sources);
        assertThat(resolver.getProperty("spring.data.redis.host")).isEqualTo("synthetic-redis");
        assertThat(resolver.getProperty("spring.data.redis.port", Integer.class)).isEqualTo(16379);
        assertThat(resolver.getProperty("spring.data.redis.password")).isEqualTo("synthetic-only");
    }
}
