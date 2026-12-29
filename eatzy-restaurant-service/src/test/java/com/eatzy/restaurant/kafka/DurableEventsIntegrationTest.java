package com.eatzy.restaurant.kafka;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.restaurant.repository.EventOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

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
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

import javax.sql.DataSource;

@SpringJUnitConfig(DurableEventsIntegrationTest.Config.class)
class DurableEventsIntegrationTest {
    @Autowired DurableEvents events;
    @Autowired EventOutboxRepository rows;
    @Autowired PlatformTransactionManager manager;

    @BeforeEach
    void clean() {
        rows.deleteAll();
    }

    @Test
    void rollbackCannotLeakAnEventToTheRelay() {
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        tx -> {
                            events.append("test-events", null, Map.of("action", "test"));
                            tx.setRollbackOnly();
                        });
        assertThat(rows.count()).isZero();
    }

    @Test
    void committedEventHasStableReplayIdentityAndPayload() throws Exception {
        events.append("test-events", "key", Map.of("action", "test"));
        var row = rows.findAll().get(0);
        assertThat(row.isPublished()).isFalse();
        assertThat(new ObjectMapper().readTree(row.getPayload()).get("eventId").asText())
                .isNotBlank();
        assertThat(row.getMessageKey()).isEqualTo("key");
    }

    @Test
    void onlyOneReplicaCanClaimTheSameDueEvent() {
        events.append("test-events", null, Map.of("action", "test"));
        var row = rows.findAll().get(0);
        var tx = new TransactionTemplate(manager);
        var now = Instant.now();
        assertThat((Integer) tx.execute(s -> rows.claim(row.getId(), now, now.plusSeconds(30))))
                .isEqualTo(1);
        assertThat((Integer) tx.execute(s -> rows.claim(row.getId(), now, now.plusSeconds(30))))
                .isZero();
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = EventOutboxRepository.class)
    @Import(DurableEvents.class)
    static class Config {
        @Bean
        ObjectMapper json() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean
        DataSource dataSource() {
            return "true".equals(System.getenv("EATZY_AUDIT_MARIADB"))
                    ? new DriverManagerDataSource(
                            "jdbc:mariadb://127.0.0.1:13317/eatzy_audit",
                            "audit",
                            "audit-local-only")
                    : new DriverManagerDataSource(
                            "jdbc:h2:mem:restaurant-outbox;DB_CLOSE_DELAY=-1", "sa", "");
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var f = new LocalContainerEntityManagerFactoryBean();
            f.setDataSource(ds);
            f.setPackagesToScan("com.eatzy.restaurant.domain");
            f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            f.setJpaPropertyMap(
                    Map.of(
                            "hibernate.hbm2ddl.auto",
                            "create-drop",
                            // The other tests use the same database, with the column names of the real one
                            "hibernate.physical_naming_strategy",
                            org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl.class.getName()));
            return f;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }
    }
}
