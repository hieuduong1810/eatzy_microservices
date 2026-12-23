package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import com.eatzy.auth.domain.*;
import com.eatzy.auth.domain.res.customerProfile.ResCustomerProfileDTO;
import com.eatzy.auth.mapper.CustomerProfileMapper;
import com.eatzy.auth.repository.*;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig({RefreshTokenIntegrationTest.TestConfiguration.class, CustomerPageQueryIntegrationTest.Config.class})
class CustomerPageQueryIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired CustomerProfileRepository profiles;
    @Autowired CustomerProfileService service;
    @Autowired EntityManagerFactory emf;
    Statistics statistics;

    @Configuration static class Config {
        @Bean CustomerProfileService customerProfiles(CustomerProfileRepository repository, UserService users) {
            return new CustomerProfileService(repository, users, new CustomerProfileMapper());
        }
    }

    @BeforeEach void seed() {
        profiles.deleteAll(); users.deleteAll(); roles.deleteAll();
        var role = new Role(); role.setName("CUSTOMER"); role.setActive(true);
        role = roles.saveAndFlush(role);
        for (int i = 0; i < 25; i++) {
            var user = users.saveAndFlush(User.builder().name(String.format("Account %02d", i))
                    .email("customer-page-" + i + "@example.test").password("synthetic-password")
                    .refreshToken("x".repeat(10000)).isActive(true).role(role).age(25)
                    .phoneNumber("0900000000").address("Synthetic address").build());
            profiles.saveAndFlush(CustomerProfile.builder().user(user)
                    .dateOfBirth(LocalDate.of(2000, 1, 2)).hometown("Synthetic hometown").build());
        }
        profiles.saveAndFlush(CustomerProfile.builder().hometown("Unlinked legacy row").build());
        statistics = emf.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true); statistics.clear();
    }

    @AfterEach void cleanup() {
        if (statistics != null) statistics.setStatisticsEnabled(false);
        profiles.deleteAll(); users.deleteAll(); roles.deleteAll();
    }

    @Test void fullPageUsesBoundedSqlWithoutHydratingCredentialsOrUserAssociations() {
        var result = service.getAllCustomerProfiles(null, PageRequest.of(0, 20, Sort.by("id")));
        assertThat(result.getMeta().getTotal()).isEqualTo(26);
        assertThat(result.getMeta().getPage()).isOne();
        var rows = (List<ResCustomerProfileDTO>) result.getResult();
        assertThat(rows).hasSize(20);
        assertThat(rows.get(0).getUser().getName()).isEqualTo("Account 00");
        assertThat(rows.get(0).getUser().getPhoneNumber()).isEqualTo("0900000000");
        assertThat(rows.get(0).getDateOfBirth()).isEqualTo(LocalDate.of(2000, 1, 2));
        assertThat(statistics.getPrepareStatementCount()).as("SQL for twenty customer profiles").isLessThanOrEqualTo(3);
        assertThat(statistics.getEntityStatistics(User.class.getName()).getLoadCount()).isZero();
        assertThat(statistics.getEntityStatistics(DriverProfile.class.getName()).getLoadCount()).isZero();
        assertThat(statistics.getEntityStatistics(CustomerProfile.class.getName()).getLoadCount()).isZero();
    }

    @Test void secondPageRetainsUnlinkedRowsAndOriginalPagination() {
        var result = service.getAllCustomerProfiles(null, PageRequest.of(1, 20, Sort.by("id")));
        var rows = (List<ResCustomerProfileDTO>) result.getResult();
        assertThat(result.getMeta().getTotal()).isEqualTo(26);
        assertThat(result.getMeta().getPage()).isEqualTo(2);
        assertThat(rows).hasSize(6);
        assertThat(rows.get(5).getUser()).isNull();
        assertThat(rows.get(5).getHometown()).isEqualTo("Unlinked legacy row");
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(3);
    }

    @Test void associationFilterAndSortKeepTheWireFields() {
        var result = service.getAllCustomerProfiles(
                (root, query, cb) -> cb.like(root.get("user").get("email"), "customer-page-%"),
                PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "user.name")));
        var rows = (List<ResCustomerProfileDTO>) result.getResult();
        assertThat(result.getMeta().getTotal()).isEqualTo(25);
        assertThat(rows).hasSize(20);
        assertThat(rows.get(0).getUser().getName()).isEqualTo("Account 24");
        assertThat(rows.get(0).getUser().getIsActive()).isTrue();
        assertThat(rows.get(0).getUser().getAge()).isEqualTo(25);
        assertThat(rows.get(0).getUser().getAddress()).isEqualTo("Synthetic address");
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(3);
    }
}
