package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import com.eatzy.auth.domain.*;
import com.eatzy.auth.domain.res.user.ResUserDTO;
import com.eatzy.auth.repository.*;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig(RefreshTokenIntegrationTest.TestConfiguration.class)
class UserPageQueryIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired AddressRepository addresses;
    @Autowired UserService service;
    @Autowired EntityManagerFactory emf;
    Statistics statistics;

    @BeforeEach void seed() {
        addresses.deleteAll(); users.deleteAll(); roles.deleteAll();
        var role = new Role(); role.setName("CUSTOMER"); role.setActive(true);
        role = roles.saveAndFlush(role);
        for (int i = 0; i < 25; i++) users.saveAndFlush(User.builder()
                .name("Account " + i).email("page-" + i + "@example.test")
                .password("synthetic").isActive(true).role(i == 24 ? null : role)
                .refreshToken("x".repeat(10000)).phoneNumber("0900000000").age(25)
                .address("Synthetic address").build());
        statistics = emf.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true); statistics.clear();
    }
    @AfterEach void reset() {
        if (statistics != null) statistics.setStatisticsEnabled(false);
        addresses.deleteAll(); users.deleteAll(); roles.deleteAll();
    }

    @Test
    void fullPageDoesNotHydrateUserProfilesOrRefreshTokens() {
        var result = service.getAllUsers(null, java.util.Set.of("ADMIN"), PageRequest.of(0, 20, Sort.by("id")));
        assertThat(result.getMeta().getTotal()).isEqualTo(25);
        assertThat(result.getMeta().getPage()).isOne();
        assertThat((java.util.List<?>) result.getResult()).hasSize(20);
        assertThat(statistics.getPrepareStatementCount()).as("bounded SQL for a 20-user page").isLessThanOrEqualTo(3);
        assertThat(statistics.getEntityStatistics(User.class.getName()).getLoadCount()).isZero();
        assertThat(statistics.getEntityStatistics(DriverProfile.class.getName()).getLoadCount()).isZero();
    }

    @Test
    void filteredSortedSecondPageKeepsRolelessAccountsAndTheDtoShape() {
        var result = service.getAllUsers((root, query, cb) -> cb.like(root.get("email"), "page-%"), java.util.Set.of("ADMIN"),
                PageRequest.of(1, 20, Sort.by("id")));
        assertThat(result.getMeta().getTotal()).isEqualTo(25);
        assertThat(result.getMeta().getPage()).isEqualTo(2);
        var items = (java.util.List<ResUserDTO>) result.getResult();
        assertThat(items).hasSize(5);
        assertThat(items.get(4).getRole()).isNull();
        assertThat(items.get(0).getRole().getName()).isEqualTo("CUSTOMER");
        assertThat(items.get(0).getPhoneNumber()).isEqualTo("0900000000");
        assertThat(items.get(0).getAge()).isEqualTo(25);
        assertThat(items.get(0).getCreatedAt()).isNotNull();
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(3);
    }
}
