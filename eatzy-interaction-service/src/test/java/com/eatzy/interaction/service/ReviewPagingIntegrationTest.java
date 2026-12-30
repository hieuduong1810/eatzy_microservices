package com.eatzy.interaction.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.eatzy.common.dto.StoreAccess;
import com.eatzy.common.security.StoreRole;
import com.eatzy.common.dto.UserDisplay;
import com.eatzy.interaction.designpattern.adapter.*;
import com.eatzy.interaction.designpattern.event.KafkaProducerService;
import com.eatzy.interaction.domain.Review;
import com.eatzy.interaction.dto.response.ResReviewDTO;
import com.eatzy.interaction.repository.ReviewRepository;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sql.DataSource;

/** Bounded SQL and equal-timestamp paging on H2 or the explicit disposable MariaDB fixture. */
@SpringJUnitConfig(ReviewPagingIntegrationTest.Config.class)
class ReviewPagingIntegrationTest {
    static final List<String> statements = new CopyOnWriteArrayList<>();

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = ReviewRepository.class)
    @Import(ReviewService.class)
    static class Config {
        @Bean
        DataSource dataSource() {
            if ("true".equals(System.getenv("EATZY_AUDIT_MARIADB")))
                return new DriverManagerDataSource(
                        "jdbc:mariadb://127.0.0.1:13317/eatzy_audit", "audit", "audit-local-only");
            return new DriverManagerDataSource(
                    "jdbc:h2:mem:review-paging-"
                            + UUID.randomUUID()
                            + ";MODE=MariaDB;DB_CLOSE_DELAY=-1",
                    "sa",
                    "");
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(ds);
            factory.setPackagesToScan("com.eatzy.interaction.domain");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(
                    Map.of(
                            "hibernate.hbm2ddl.auto",
                            "create-drop",
                            "hibernate.session_factory.statement_inspector",
                            (org.hibernate.resource.jdbc.spi.StatementInspector)
                                    sql -> {
                                        statements.add(sql);
                                        return sql;
                                    }));
            return factory;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory f) {
            return new JpaTransactionManager(f);
        }

        @Bean
        AuthServiceClient auth() {
            return mock(AuthServiceClient.class);
        }

        @Bean
        OrderServiceClient orders() {
            return mock(OrderServiceClient.class);
        }

        @Bean
        RestaurantServiceClient restaurants() {
            return mock(RestaurantServiceClient.class);
        }

        @Bean
        UserScoringService scoring() {
            return mock(UserScoringService.class);
        }

        @Bean
        KafkaProducerService publisher() {
            return mock(KafkaProducerService.class);
        }
    }

    @Autowired ReviewRepository rows;
    @Autowired ReviewService service;
    @Autowired AuthServiceClient auth;
    @Autowired RestaurantServiceClient restaurants;
    @Autowired DataSource dataSource;

    @BeforeEach
    void setup() {
        reset(auth, restaurants);
        rows.deleteAll();
        List<Review> data = new ArrayList<>();
        for (long i = 1; i <= 120; i++) data.add(review(i + 1000, 1, 7, "restaurant"));
        data.add(review(1001, 1, 42, "driver"));
        for (long i = 1; i <= 5; i++) data.add(review(i + 2000, 2, 8, "restaurant"));
        rows.saveAllAndFlush(data);
        statements.clear();
        when(auth.getUserDisplay(anyList()))
                .thenAnswer(
                        call -> {
                            assertThat(
                                            org.springframework.transaction.support
                                                    .TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            List<Long> ids = call.getArgument(0);
                            return ids.stream()
                                    .map(id -> new UserDisplay(id, "User " + id))
                                    .toList();
                        });
        ReviewPagingHttpTest.as(1, "CUSTOMER");
    }

    @AfterEach
    void clear() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    Review review(long order, long customer, long target, String type) {
        return Review.builder()
                .orderId(order)
                .customerId(customer)
                .targetId(target)
                .reviewTarget(type)
                .targetName("Same Name")
                .rating(4)
                .comment("Fixture")
                .createdAt(Instant.parse("2026-10-31T00:00:00Z"))
                .build();
    }

    @Test
    void customerPagesAreCompleteDisjointAndDeterministicForTimestampTies() throws Exception {
        var first = service.getReviewsByCustomerPage(1L, PageRequest.of(0, 999));
        var second = service.getReviewsByCustomerPage(1L, PageRequest.of(1, 100));
        assertThat(first.getMeta().getPageSize()).isEqualTo(100);
        assertThat(first.getMeta().getTotal()).isEqualTo(121);
        var one = reviews(first);
        var two = reviews(second);
        assertThat(one).hasSize(100);
        assertThat(two).hasSize(21);
        var ids = new ArrayList<Long>();
        one.forEach(r -> ids.add(r.getId()));
        two.forEach(r -> ids.add(r.getId()));
        assertThat(new HashSet<>(ids)).hasSize(121);
        assertThat(ids).isSortedAccordingTo(Comparator.reverseOrder());
        assertThat(one).allSatisfy(r -> assertThat(r.getCustomer().getId()).isEqualTo(1));
        assertThat(two).allSatisfy(r -> assertThat(r.getCustomer().getId()).isEqualTo(1));
        assertThat(
                        reviews(service.getReviewsByCustomerPage(1L, PageRequest.of(0, 100)))
                                .stream()
                                .map(ResReviewDTO::getId)
                                .toList())
                .isEqualTo(ids.subList(0, 100));
    }

    @Test
    void legacyArraysFetchOnlyOneHundredAndOneRowsAndRejectBeforeDisplayLookup() {
        assertThat(rows.findByCustomerId(1L, PageRequest.of(0, 101))).hasSize(101);
        assertThatThrownBy(() -> service.getReviewsByCustomerId(1L))
                .isInstanceOfSatisfying(
                        org.springframework.web.server.ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(413));
        verifyNoInteractions(auth);
        var selects =
                statements.stream()
                        .filter(
                                sql ->
                                        sql.toLowerCase(Locale.ROOT).startsWith("select")
                                                && sql.contains("from reviews"))
                        .toList();
        assertThat(selects)
                .hasSize(2)
                .allSatisfy(
                        sql ->
                                assertThat(sql.toLowerCase(Locale.ROOT))
                                        .containsAnyOf("limit ", "fetch first "));
    }

    @Test
    void stableTargetIdDoesNotMergeRestaurantsWithTheSameName() {
        var stable = service.getReviewsByTargetId("restaurant", 7L, PageRequest.of(0, 100));
        var legacyName =
                service.getReviewsByTargetPage("restaurant", "Same Name", PageRequest.of(1, 100));
        assertThat(stable.getMeta().getTotal()).isEqualTo(120);
        assertThat(legacyName.getMeta().getTotal()).isEqualTo(125);
        assertThat(reviews(legacyName)).hasSize(25);
        assertThatThrownBy(() -> service.getReviewsByTarget("restaurant", "Same Name"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test
    void unauthorizedCustomerIsRejectedWithoutSqlOrAuthLookup() {
        assertThatThrownBy(() -> service.getReviewsByCustomerPage(2L, PageRequest.of(0, 100)))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(statements).isEmpty();
        verifyNoInteractions(auth);
    }

    @Test
    void ownerRestaurantPageUsesItsStableIdAndCapsRequestedSize() throws Exception {
        ReviewPagingHttpTest.as(3, "RESTAURANT");
        when(restaurants.getMyAccess()).thenReturn(StoreAccess.of(7L, StoreRole.OWNER));
        var result = service.getReviewsByMyRestaurant(null, PageRequest.of(0, 999));
        assertThat(result.getMeta().getPageSize()).isEqualTo(100);
        assertThat(result.getMeta().getTotal()).isEqualTo(120);
        assertThat(reviews(result)).hasSize(100);
    }

    @Test
    void pageBeyondTheEndHasEmptyResultAndNoDisplayRpc() throws Exception {
        var result = service.getReviewsByCustomerPage(1L, PageRequest.of(9, 100));
        assertThat(reviews(result)).isEmpty();
        assertThat(result.getMeta().getTotal()).isEqualTo(121);
        verifyNoInteractions(auth);
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(
            named = "EATZY_AUDIT_MARIADB",
            matches = "true")
    void paginationIndexesExistInTheMariaDbModelFixture() throws Exception {
        var jdbc = new JdbcTemplate(dataSource);
        for (String name :
                List.of("idx_review_customer_created", "idx_review_legacy_target_created")) {
            Long columns =
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM information_schema.statistics WHERE"
                                    + " table_schema=DATABASE() AND table_name='reviews' AND"
                                    + " index_name=?",
                            Long.class,
                            name);
            assertThat(columns).isGreaterThanOrEqualTo(3);
        }
    }

    @SuppressWarnings("unchecked")
    List<ResReviewDTO> reviews(com.eatzy.common.dto.ResultPaginationDTO page) {
        return (List<ResReviewDTO>) page.getResult();
    }
}
