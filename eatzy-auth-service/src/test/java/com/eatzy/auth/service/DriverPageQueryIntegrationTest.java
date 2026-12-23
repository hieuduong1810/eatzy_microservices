package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;
import com.eatzy.auth.domain.*;
import com.eatzy.auth.domain.res.driverProfile.ResDriverProfileDTO;
import com.eatzy.auth.mapper.DriverProfileMapper;
import com.eatzy.auth.repository.*;
import com.eatzy.common.constant.StatusEnum;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig({RefreshTokenIntegrationTest.TestConfiguration.class, DriverPageQueryIntegrationTest.Config.class})
class DriverPageQueryIntegrationTest {
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired DriverProfileRepository profiles;
    @Autowired DriverProfileService service;
    @Autowired EntityManagerFactory emf;
    final Map<Long, ResDriverProfileDTO> expected = new HashMap<>();
    Statistics statistics;

    @Configuration static class Config {
        @Bean DriverProfileService drivers(DriverProfileRepository repository, UserService users) {
            return new DriverProfileService(repository, users, new DriverProfileMapper(),
                    mock(DriverGeoProjectionService.class), mock(com.eatzy.auth.kafka.AuthMessagePublisher.class),
                    mock(DriverKycRevisionService.class));
        }
    }

    @BeforeEach void seed() {
        profiles.deleteAll(); users.deleteAll(); roles.deleteAll();
        var role = new Role(); role.setName("DRIVER"); role.setActive(true);
        role = roles.saveAndFlush(role);
        var inactiveRole = new Role(); inactiveRole.setName("ROLE_DRIVER"); inactiveRole.setActive(false);
        inactiveRole = roles.saveAndFlush(inactiveRole);
        for (int i = 0; i < 25; i++) {
            var user = users.saveAndFlush(User.builder().name(String.format("Driver %02d", i))
                    .email("driver-page-" + i + "@example.test").password("synthetic-password")
                    .refreshToken("x".repeat(10000)).isActive(i != 1).role(i == 24 ? null : i == 5 ? inactiveRole : role)
                    .gender(com.eatzy.common.constant.GenderEnum.MALE)
                    .age(25).phoneNumber("0900000000").address("Synthetic address").build());
            var profile = DriverKycTestData.approved(DriverProfile.builder().user(user)
                    .status("OFFLINE").completedTrips(12).codLimit(new BigDecimal("100000.00"))
                    .currentLatitude(new BigDecimal("10.50000000")).currentLongitude(new BigDecimal("106.50000000"))
                    .averageRating(new BigDecimal("4.50")).build());
            if (i == 2) profile.setDriverLicenseExpiry(LocalDate.of(2000, 1, 1));
            if (i == 3) {
                profile.setNationalIdStatus(StatusEnum.REJECTED);
                profile.setNationalIdRejectionReason("Synthetic rejection");
            }
            if (i == 4) profile.setBankAccountNumber(null);
            profile = profiles.saveAndFlush(profile);
            expected.put(profile.getId(), new DriverProfileMapper().convertToResDriverProfileDTO(profile));
        }
        var orphan = profiles.saveAndFlush(DriverProfile.builder().status("OFFLINE").build());
        expected.put(orphan.getId(), new DriverProfileMapper().convertToResDriverProfileDTO(orphan));
        statistics = emf.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true); statistics.clear();
    }

    @AfterEach void cleanup() {
        if (statistics != null) statistics.setStatisticsEnabled(false);
        profiles.deleteAll(); users.deleteAll(); roles.deleteAll();
    }

    void assertSameDto(List<ResDriverProfileDTO> rows) {
        for (var row : rows) assertThat(row).usingRecursiveComparison()
                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class).isEqualTo(expected.get(row.getId()));
    }

    @Test void fullPageKeepsAllDocumentFieldsAndKycPolicyWithBoundedSql() {
        var result = service.getAllDriverProfiles(null, PageRequest.of(0, 20, Sort.by("id")));
        var rows = (List<ResDriverProfileDTO>) result.getResult();
        assertThat(result.getMeta().getTotal()).isEqualTo(26);
        assertThat(rows).hasSize(20);
        assertSameDto(rows);
        assertThat(rows.get(0).isKycEligible()).isTrue();
        assertThat(rows.subList(1, 6)).allSatisfy(row -> assertThat(row.isKycEligible()).isFalse());
        assertThat(statistics.getPrepareStatementCount()).as("SQL for twenty driver profiles").isLessThanOrEqualTo(3);
        assertThat(statistics.getEntityStatistics(User.class.getName()).getLoadCount()).isZero();
        assertThat(statistics.getEntityStatistics(CustomerProfile.class.getName()).getLoadCount()).isZero();
        assertThat(statistics.getEntityStatistics(DriverProfile.class.getName()).getLoadCount()).isZero();
        assertThat(statistics.getEntityStatistics(Role.class.getName()).getLoadCount()).isZero();
    }

    @Test void secondPageKeepsRolelessAndUnlinkedProfiles() {
        var result = service.getAllDriverProfiles(null, PageRequest.of(1, 20, Sort.by("id")));
        var rows = (List<ResDriverProfileDTO>) result.getResult();
        assertThat(result.getMeta().getTotal()).isEqualTo(26);
        assertThat(result.getMeta().getPage()).isEqualTo(2);
        assertThat(rows).hasSize(6);
        assertSameDto(rows);
        assertThat(rows.get(4).isKycEligible()).isFalse();
        assertThat(rows.get(5).getUser()).isNull();
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(3);
    }

    @Test void associationFilterAndSortKeepPaginationAndAllDtoFields() {
        var result = service.getAllDriverProfiles(
                (root, query, cb) -> cb.like(root.get("user").get("email"), "driver-page-%"),
                PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "user.name")));
        var rows = (List<ResDriverProfileDTO>) result.getResult();
        assertThat(result.getMeta().getTotal()).isEqualTo(25);
        assertThat(rows).hasSize(20);
        assertThat(rows.get(0).getUser().getName()).isEqualTo("Driver 24");
        assertSameDto(rows);
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(3);
    }
}
