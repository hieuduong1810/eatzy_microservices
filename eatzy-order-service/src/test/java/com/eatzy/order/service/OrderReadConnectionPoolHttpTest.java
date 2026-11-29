package com.eatzy.order.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.eatzy.order.domain.Order;
import com.eatzy.order.repository.OrderRepository;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Actual servlet/JPA connection lifecycle, using one connection to expose nested borrowing. */
@SpringBootTest(classes = OrderReadConnectionPoolHttpTest.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.cloud.config.enabled=false", "spring.config.import=",
                "eureka.client.enabled=false", "spring.flyway.enabled=false",
                "management.tracing.enabled=false", "spring.security.user.password=synthetic-test-only",
                "spring.jpa.hibernate.ddl-auto=create-drop", "logging.config=classpath:order-pool-logback.xml"})
class OrderReadConnectionPoolHttpTest {
    @Value("${local.server.port}") int port;
    @Autowired HikariDataSource database;

    @Test
    void ownershipReadThenSnapshotCompletesWithOneConnectionAndReturnsItToThePool() throws Exception {
        var http = HttpClient.newHttpClient();
        var workers = Executors.newFixedThreadPool(3);
        try {
            var requests = new ArrayList<Future<HttpResponse<String>>>();
            for (int i = 0; i < 6; i++) requests.add(workers.submit(() -> http.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/fixture/read"))
                            .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString())));
            for (var request : requests) {
                var response = request.get(10, TimeUnit.SECONDS);
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.body()).isEqualTo("0");
            }
            assertThat(database.getHikariPoolMXBean().getActiveConnections()).isZero();
        } finally { workers.shutdownNow(); }
    }

    @Configuration
    @EnableAutoConfiguration
    @AutoConfigurationPackage(basePackageClasses = Order.class)
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = OrderRepository.class)
    @Import({OrderReadBatchReader.class, Endpoint.class})
    static class Application {
        @Bean(destroyMethod = "close") HikariDataSource database() {
            var pool = new HikariDataSource();
            pool.setJdbcUrl("jdbc:h2:mem:order-read-pool;DB_CLOSE_DELAY=-1");
            pool.setUsername("sa");
            pool.setMaximumPoolSize(1);
            pool.setMinimumIdle(1);
            pool.setConnectionTimeout(500);
            return pool;
        }
        @Bean SecurityFilterChain security(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a -> a.dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                    .requestMatchers("/fixture/read").permitAll()
                    .anyRequest().denyAll()).build();
        }
    }

    @RestController
    static class Endpoint {
        private final OrderRepository orders;
        private final OrderReadBatchReader snapshots;
        Endpoint(OrderRepository orders, OrderReadBatchReader snapshots) {
            this.orders = orders;
            this.snapshots = snapshots;
        }
        @GetMapping("/fixture/read") int read() {
            // Mirrors the persisted ownership lookup before a separate snapshot transaction.
            orders.findById(999L);
            return snapshots.active(999L).orders().size();
        }
    }
}
