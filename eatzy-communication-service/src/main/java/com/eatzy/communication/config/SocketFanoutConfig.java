package com.eatzy.communication.config;

import com.eatzy.communication.service.RedisSocketFanout;

import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.*;

@Configuration
public class SocketFanoutConfig {
    @Bean
    public org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor socketFanoutExecutor() {
        var executor = new org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(1000);
        executor.setThreadNamePrefix("ws-fanout-");
        executor.setRejectedExecutionHandler(
                new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        return executor;
    }

    @Bean
    public RedisMessageListenerContainer socketRedisListenerContainer(
            RedisConnectionFactory factory,
            RedisSocketFanout listener,
            @org.springframework.beans.factory.annotation.Qualifier("socketFanoutExecutor")
                    java.util.concurrent.Executor executor) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.setTaskExecutor(executor);
        container.addMessageListener(listener, new ChannelTopic(RedisSocketFanout.CHANNEL));
        return container;
    }
}
