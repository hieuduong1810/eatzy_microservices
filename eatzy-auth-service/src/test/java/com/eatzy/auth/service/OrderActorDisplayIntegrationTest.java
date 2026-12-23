package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;

import com.eatzy.auth.controller.OrderActorDisplayController;
import com.eatzy.auth.domain.*;
import com.eatzy.auth.repository.*;
import com.eatzy.common.dto.OrderActorBatch;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@SpringJUnitConfig(RefreshTokenIntegrationTest.TestConfiguration.class)
@Transactional
class OrderActorDisplayIntegrationTest {
    @Autowired UserRepository users;
    @Autowired DriverProfileRepository profiles;
    @Autowired RoleRepository roles;
    @Autowired EntityManager entityManager;

    @Test
    void oneHundredDriversUseExactlyTwoFlatQueriesWithoutKycOrSessionData() throws Exception {
        var role = new Role();
        role.setName("DRIVER");
        role.setActive(true);
        role = roles.saveAndFlush(role);
        var ids = new ArrayList<Long>();
        for (int i = 0; i < 100; i++) {
            var user =
                    users.saveAndFlush(
                            User.builder()
                                    .name("Synthetic driver")
                                    .email(UUID.randomUUID() + "@example.test")
                                    .password("SYNTHETIC_PASSWORD")
                                    .refreshToken("SYNTHETIC_REFRESH")
                                    .isActive(i != 0)
                                    .role(role)
                                    .build());
            profiles.saveAndFlush(
                    DriverProfile.builder()
                            .user(user)
                            .status("UNAVAILABLE")
                            .reservedOrderId(123L)
                            .nationalIdFront("SYNTHETIC_KYC")
                            .build());
            ids.add(user.getId());
        }
        entityManager.clear();
        var stats =
                entityManager
                        .getEntityManagerFactory()
                        .unwrap(org.hibernate.SessionFactory.class)
                        .getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        var batch =
                new OrderActorDisplayController(users, profiles)
                        .display(new OrderActorBatch.Request(ids, ids));
        assertThat(batch.users()).hasSize(100);
        assertThat(batch.drivers()).hasSize(100);
        assertThat(stats.getPrepareStatementCount()).isEqualTo(2);
        assertThat(batch.drivers())
                .filteredOn(d -> d.userId().equals(ids.get(0)))
                .allMatch(d -> !d.active());
        assertThat(batch.drivers()).allMatch(d -> d.reservedOrderId().equals(123L));
        var json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(batch);
        assertThat(json)
                .doesNotContain(
                        "SYNTHETIC_KYC", "SYNTHETIC_PASSWORD", "SYNTHETIC_REFRESH", "sessionId");
        assertThat(stats.getPrepareStatementCount()).isEqualTo(2);
    }

    @Test
    void emptyBatchDoesNotQueryDatabase() {
        var stats =
                entityManager
                        .getEntityManagerFactory()
                        .unwrap(org.hibernate.SessionFactory.class)
                        .getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        var result =
                new OrderActorDisplayController(users, profiles)
                        .display(new OrderActorBatch.Request(List.of(), List.of()));
        assertThat(result.users()).isEmpty();
        assertThat(result.drivers()).isEmpty();
        assertThat(stats.getPrepareStatementCount()).isZero();
    }
}
