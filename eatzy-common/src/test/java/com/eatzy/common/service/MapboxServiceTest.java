package com.eatzy.common.service;

import static org.assertj.core.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

class MapboxServiceTest {
    private MapboxService strictService() {
        MapboxService service = new MapboxService(200, 100);
        ReflectionTestUtils.setField(service, "accessToken", "synthetic-secret");
        ReflectionTestUtils.setField(service, "directionsBaseUrl", "https://routing.invalid/");
        return service;
    }

    @Test
    void integerMetersAreAcceptedWithoutLosingKilometerPrecision() {
        var service = strictService();
        var server =
                org.springframework.test.web.client.MockRestServiceServer.bindTo(
                                (org.springframework.web.client.RestTemplate)
                                        ReflectionTestUtils.getField(service, "restTemplate"))
                        .build();
        server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.anything())
                .andRespond(
                        org.springframework.test.web.client.response.MockRestResponseCreators
                                .withSuccess(
                                        "{\"routes\":[{\"distance\":1234}]}",
                                        org.springframework.http.MediaType.APPLICATION_JSON));
        assertThat(
                        service.getRequiredDrivingDistance(
                                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN))
                .isEqualByComparingTo("1.234");
        server.verify();
    }

    @Test
    void unavailableProviderIsAnErrorWithoutItsTokenBearingUrl() {
        var service = strictService();
        var server =
                org.springframework.test.web.client.MockRestServiceServer.bindTo(
                                (org.springframework.web.client.RestTemplate)
                                        ReflectionTestUtils.getField(service, "restTemplate"))
                        .build();
        server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.anything())
                .andRespond(
                        org.springframework.test.web.client.response.MockRestResponseCreators
                                .withStatus(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS));
        assertThatThrownBy(
                        () ->
                                service.getRequiredDrivingDistance(
                                        BigDecimal.ONE,
                                        BigDecimal.ONE,
                                        BigDecimal.TEN,
                                        BigDecimal.TEN))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("503")
                .hasMessageNotContaining("synthetic-secret")
                .hasMessageNotContaining("routing.invalid");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"NoRoute", "NoSegment"})
    void validEmptyRouteIsDistinctFromProviderFailure(String code) {
        var service = strictService();
        var server =
                org.springframework.test.web.client.MockRestServiceServer.bindTo(
                                (org.springframework.web.client.RestTemplate)
                                        ReflectionTestUtils.getField(service, "restTemplate"))
                        .build();
        server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.anything())
                .andRespond(
                        org.springframework.test.web.client.response.MockRestResponseCreators
                                .withSuccess(
                                        "{\"code\":\"" + code + "\"}",
                                        org.springframework.http.MediaType.APPLICATION_JSON));
        assertThat(
                        service.getRequiredDrivingDistance(
                                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN))
                .isNull();
    }

    @Test
    void stalledProviderReturnsFallbackWithinReadTimeout() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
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
            MapboxService service = new MapboxService(200, 100);
            ReflectionTestUtils.setField(service, "accessToken", "test-only");
            ReflectionTestUtils.setField(
                    service,
                    "directionsBaseUrl",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/");
            long start = System.nanoTime();
            assertThat(
                            service.getDrivingDistance(
                                    BigDecimal.ONE, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN))
                    .isNull();
            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isLessThan(Duration.ofSeconds(3));
        } finally {
            release.countDown();
            server.stop(0);
        }
    }

    @Test
    void zeroOrNegativeTimeoutCannotDisableTheBound() {
        assertThatIllegalArgumentException().isThrownBy(() -> new MapboxService(0, 100));
        assertThatIllegalArgumentException().isThrownBy(() -> new MapboxService(100, -1));
    }
}
