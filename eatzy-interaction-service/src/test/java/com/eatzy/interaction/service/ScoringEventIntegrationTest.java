package com.eatzy.interaction.service;

import com.eatzy.interaction.repository.*;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import static org.assertj.core.api.Assertions.*;

@SpringJUnitConfig(ScoringEventIntegrationTest.Config.class)
class ScoringEventIntegrationTest {
    @Autowired ScoringEventProcessor processor;
    @Autowired ScoringInboxRepository inbox;
    @Autowired UserRestaurantScoreRepository restaurants;
    @Autowired UserTypeScoreRepository types;
    @Autowired DataSource dataSource;
    @BeforeEach void reset() {inbox.deleteAll();restaurants.deleteAll();types.deleteAll();}
    ConsumerRecord<String,Map<String,Object>> event(long offset,List<?> ids) {
        return new ConsumerRecord<>("order_events_topic",0,offset,"user",Map.of("action","PLACED","userId",1,"restaurantId",2,"restaurantTypeIds",ids));
    }
    @Test void integerJsonIdsAreConvertedAndOneOffsetIsAppliedOnce() {
        processor.process(event(1,List.of(3,4)));processor.process(event(1,List.of(3,4)));
        assertThat(restaurants.findByUserIdAndRestaurantId(1L,2L).orElseThrow().getScore()).isEqualTo(10);
        assertThat(types.findByUserIdAndRestaurantTypeId(1L,3L).orElseThrow().getScore()).isEqualTo(5);assertThat(inbox.count()).isOne();
    }
    @Test
    @SuppressWarnings("unchecked")
    void actualJsonSerializerRoundTripKeepsSmallIntegerAndLargeLongTypeIds() {
        try (var serializer = new org.springframework.kafka.support.serializer.JsonSerializer<Map<String,Object>>();
             var deserializer = new org.springframework.kafka.support.serializer.JsonDeserializer<>(Map.class, false)) {
            var headers = new org.apache.kafka.common.header.internals.RecordHeaders();
            Map<String,Object> original = Map.of("action", "PLACED", "userId", 1, "restaurantId", 2,
                    "restaurantTypeIds", List.of(3, 2147483648L));
            var bytes = serializer.serialize("order_events_topic", headers, original);
            Map<String,Object> decoded = deserializer.deserialize("order_events_topic", headers, bytes);
            var ids = (List<?>) decoded.get("restaurantTypeIds");
            assertThat(ids.get(0)).isInstanceOf(Integer.class);
            assertThat(ids.get(1)).isInstanceOf(Long.class);
            var record = new ConsumerRecord<String,Map<String,Object>>("order_events_topic", 0, 99, "user", decoded);
            processor.process(record);
            assertThat(types.findByUserIdAndRestaurantTypeId(1L,3L).orElseThrow().getScore()).isEqualTo(5);
            assertThat(types.findByUserIdAndRestaurantTypeId(1L,2147483648L).orElseThrow().getScore()).isEqualTo(5);
            assertThat(restaurants.findByUserIdAndRestaurantId(1L,2L).orElseThrow().getScore()).isEqualTo(10);
        }
    }
    @Test
    void realTypeWriteFailureRollsBackEarlierRestaurantTypeAndInboxWritesThenCanReplay() {
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        jdbc.execute("alter table user_type_scores add constraint ck_audit_type_failure check (restaurant_type_id <> 4)");
        try {
            assertThatThrownBy(() -> processor.process(event(7, List.of(3,4))))
                    .hasRootCauseInstanceOf(java.sql.SQLException.class);
            assertThat(inbox.count()).isZero();
            assertThat(restaurants.count()).isZero();
            assertThat(types.count()).isZero();
        } finally {
            jdbc.execute("alter table user_type_scores drop constraint ck_audit_type_failure");
        }
        processor.process(event(7, List.of(3,4)));
        assertThat(inbox.count()).isOne();
        assertThat(restaurants.findByUserIdAndRestaurantId(1L,2L).orElseThrow().getScore()).isEqualTo(10);
        assertThat(types.findByUserIdAndRestaurantTypeId(1L,3L).orElseThrow().getScore()).isEqualTo(5);
        assertThat(types.findByUserIdAndRestaurantTypeId(1L,4L).orElseThrow().getScore()).isEqualTo(5);
    }
    @Test void oldPointsFadeBeforeNewOnesAreAdded() {
        processor.process(event(1,List.of(3)));
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        var old = java.sql.Timestamp.valueOf(java.time.LocalDate.now().withDayOfMonth(15).minusMonths(1).atStartOfDay());
        jdbc.update("update user_restaurant_scores set last_updated=?", old);
        jdbc.update("update user_type_scores set last_updated=?", old);
        processor.process(event(2,List.of(3)));
        assertThat(restaurants.findByUserIdAndRestaurantId(1L,2L).orElseThrow().getScore()).isEqualTo(18);
        assertThat(types.findByUserIdAndRestaurantTypeId(1L,3L).orElseThrow().getScore()).isEqualTo(9);
        processor.process(event(3,List.of(3)));
        assertThat(restaurants.findByUserIdAndRestaurantId(1L,2L).orElseThrow().getScore()).isEqualTo(28);
    }
    @Test void stableOutboxIdDeduplicatesAcrossKafkaOffsets() {
        var first=event(1,List.of(3));var replay=event(2,List.of(3));
        first.headers().add("event-id","outbox:1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        replay.headers().add("event-id","outbox:1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        processor.process(first);processor.process(replay);assertThat(inbox.count()).isOne();
        assertThat(restaurants.findByUserIdAndRestaurantId(1L,2L).orElseThrow().getScore()).isEqualTo(10);
    }
    @Test void malformedEventRollsBackInboxAndCanBeRetried() {
        assertThatThrownBy(()->processor.process(event(1,List.of("not-an-id")))).isInstanceOf(IllegalArgumentException.class);
        assertThat(inbox.count()).isZero();assertThat(restaurants.count()).isZero();
        processor.process(event(1,List.of(3)));assertThat(inbox.count()).isOne();
    }
    @Test void concurrentIndependentEventsDoNotLoseScoreIncrements() throws Exception {
        var pool=Executors.newFixedThreadPool(4);var go=new CountDownLatch(1);List<Future<?>> work=new ArrayList<>();
        try {
            for(int i=1;i<=4;i++) {final int offset=i;work.add(pool.submit(()->{go.await();processor.process(event(offset,List.of(3)));return null;}));}
            go.countDown();for(var f:work)f.get(15,TimeUnit.SECONDS);
            assertThat(restaurants.findByUserIdAndRestaurantId(1L,2L).orElseThrow().getScore()).isEqualTo(40);
            assertThat(types.findByUserIdAndRestaurantTypeId(1L,3L).orElseThrow().getScore()).isEqualTo(20);
        } finally {pool.shutdownNow();}
    }
    @Configuration @EnableTransactionManagement @EnableJpaRepositories(basePackageClasses=ScoringInboxRepository.class)
    @Import({ScoringEventProcessor.class,UserScoringService.class})
    static class Config {
        @Bean DataSource dataSource() {
            if("true".equals(System.getenv("EATZY_AUDIT_MARIADB"))) return new DriverManagerDataSource("jdbc:mariadb://127.0.0.1:13317/eatzy_audit","audit","audit-local-only"); return new DriverManagerDataSource("jdbc:h2:mem:scoring;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000","sa",""); }
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var f=new LocalContainerEntityManagerFactoryBean();f.setDataSource(ds);f.setPackagesToScan("com.eatzy.interaction.domain");
            f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());f.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","create-drop"));return f;
        }
        @Bean PlatformTransactionManager transactionManager(EntityManagerFactory f) {return new JpaTransactionManager(f);}
    }
}
