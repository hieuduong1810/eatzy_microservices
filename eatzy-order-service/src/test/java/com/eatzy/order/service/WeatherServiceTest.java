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
        server.createContext("/warmup/weather", exchange -> {
            byte[] body = "{\"weather\":[{\"id\":800,\"main\":\"Clear\",\"description\":\"clear sky\"}]}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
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
            // Measure the stalled socket budget, excluding one-time HTTP/Jackson bootstrap.
            ReflectionTestUtils.setField(
                    service, "baseUrl", "http://127.0.0.1:" + server.getAddress().getPort() + "/warmup");
            assertThat(service.getCurrentWeather(BigDecimal.ONE, BigDecimal.TEN)).isNotNull();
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
