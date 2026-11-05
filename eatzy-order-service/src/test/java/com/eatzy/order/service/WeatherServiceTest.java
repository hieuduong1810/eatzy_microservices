package com.eatzy.order.service;

import static org.assertj.core.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

class WeatherServiceTest {
    @Test
    void stalledProviderFallsBackWithoutHoldingTheRequestIndefinitely() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/weather",
                exchange -> {
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        exchange.close();
                    }
                });
        server.start();
        try {
            WeatherService service = new WeatherService(200, 100);
            ReflectionTestUtils.setField(service, "apiKey", "test-only");
            ReflectionTestUtils.setField(
                    service, "baseUrl", "http://127.0.0.1:" + server.getAddress().getPort());
            long start = System.nanoTime();
            assertThat(service.getWeatherMultiplier(BigDecimal.ONE, BigDecimal.TEN))
                    .isEqualByComparingTo(BigDecimal.ONE);
            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isLessThan(Duration.ofSeconds(3));
        } finally {
            release.countDown();
            server.stop(0);
        }
    }
}
