package com.eatzy.communication.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.*;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.*;
import java.util.concurrent.*;

@EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_REDIS", matches = "true")
class RedisFanoutIntegrationTest {




    @Test
    void publicationFromOneReplicaReachesBothReplicasLocalSocketRouters() throws Exception {
        var connection = new LettuceConnectionFactory("127.0.0.1", 16379);
        connection.afterPropertiesSet();
        connection.start();
        var firstRouter = mock(SimpMessagingTemplate.class);
        var secondRouter = mock(SimpMessagingTemplate.class);
        var received = new CountDownLatch(2);
        var executor = Executors.newFixedThreadPool(4);
        var one = new RedisMessageListenerContainer();
        var two = new RedisMessageListenerContainer();
        try {
            doAnswer(
                            i -> {
                                received.countDown();
                                return null;
                            })
                    .when(firstRouter)
                    .convertAndSendToUser(eq("a@example.test"), eq("/queue/orders"), any(), org.mockito.ArgumentMatchers.<Map<String,Object>>any());
            doAnswer(
                            i -> {
                                received.countDown();
                                return null;
                            })
                    .when(secondRouter)
                    .convertAndSendToUser(eq("a@example.test"), eq("/queue/orders"), any(), org.mockito.ArgumentMatchers.<Map<String,Object>>any());
            var redis = new StringRedisTemplate(connection);
            var json = new ObjectMapper().findAndRegisterModules();
            var first = new RedisSocketFanout(redis, firstRouter, json);
            var second = new RedisSocketFanout(redis, secondRouter, json);
            one.setConnectionFactory(connection);
            one.setTaskExecutor(executor);
            one.addMessageListener(first, new ChannelTopic(RedisSocketFanout.CHANNEL));
            one.afterPropertiesSet();
            one.start();
            two.setConnectionFactory(connection);
            two.setTaskExecutor(executor);
            two.addMessageListener(second, new ChannelTopic(RedisSocketFanout.CHANNEL));
            two.afterPropertiesSet();
            two.start();
            first.publish(
                    "a@example.test",
                    "/queue/orders",
                    Map.of("orderId", 123, "type", "ORDER_STATUS"), 1L);
            assertThat(received.await(10, TimeUnit.SECONDS)).isTrue();
            verify(firstRouter, times(1))
                    .convertAndSendToUser(
                            eq("a@example.test"),
                            eq("/queue/orders"),
                            argThat(p -> p.toString().contains("123")), org.mockito.ArgumentMatchers.<Map<String,Object>>argThat(
                                    headers -> Long.valueOf(1L).equals(headers.get(RedisSocketFanout.RECIPIENT_ID_HEADER))));
            verify(secondRouter, times(1))
                    .convertAndSendToUser(
                            eq("a@example.test"),
                            eq("/queue/orders"),
                            argThat(p -> p.toString().contains("123")), org.mockito.ArgumentMatchers.<Map<String,Object>>argThat(
                                    headers -> Long.valueOf(1L).equals(headers.get(RedisSocketFanout.RECIPIENT_ID_HEADER))));
        } finally {
            one.destroy();
            two.destroy();
            executor.shutdownNow();
            connection.destroy();
        }
    }


}
