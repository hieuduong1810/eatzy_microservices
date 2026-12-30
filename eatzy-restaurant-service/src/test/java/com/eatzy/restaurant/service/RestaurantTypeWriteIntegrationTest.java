package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.common.config.FormatRestResponse;
import com.eatzy.common.exception.GlobalException;
import com.eatzy.restaurant.controller.RestaurantTypeController;
import com.eatzy.restaurant.domain.RestaurantType;
import com.eatzy.restaurant.repository.RestaurantTypeRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.concurrent.*;

/** HTTP binding/advice and the real transactional service/repository; no test transaction. */
@SpringJUnitConfig({
    StockReservationIntegrationTest.Config.class,
    RestaurantTypeWriteIntegrationTest.Config.class
})
class RestaurantTypeWriteIntegrationTest {
    @Autowired RestaurantTypeService service;

    @Autowired
    @Qualifier("gatedRestaurantTypes")
    RestaurantTypeRepository rows;

    @Autowired
    @Qualifier("restaurantTypeRepository")
    RestaurantTypeRepository actual;

    @Autowired com.eatzy.restaurant.repository.RestaurantRepository restaurants;

    MockMvc mvc;

    @Configuration
    @Import(RestaurantTypeService.class)
    static class Config {
        @Bean
        @Primary
        RestaurantTypeRepository gatedRestaurantTypes(
                @Qualifier("restaurantTypeRepository") RestaurantTypeRepository delegate) {
            return mock(
                    RestaurantTypeRepository.class,
                    org.mockito.AdditionalAnswers.delegatesTo(delegate));
        }
    }

    @BeforeEach
    void setup() {
        reset(rows);
        restaurants.deleteAll();
        actual.deleteAll();
        as("ADMIN");
        mvc =
                MockMvcBuilders.standaloneSetup(new RestaurantTypeController(service))
                        .setMessageConverters(
                                new org.springframework.http.converter.json
                                        .MappingJackson2HttpMessageConverter(
                                        new ObjectMapper().findAndRegisterModules()))
                        .setControllerAdvice(new GlobalException(), new FormatRestResponse())
                        .build();
    }

    @AfterEach
    void clean() {
        reset(rows);
        restaurants.deleteAll();
        actual.deleteAll();
        SecurityContextHolder.clearContext();
    }

    @Test
    void deletingTypeRemovesOnlyItsJoinRowsAndPreservesRestaurants() {
        var removed = seed("remove-type", 1);
        var kept = seed("keep-type", 2);
        link("first", removed, kept);
        link("second", removed, kept);
        service.deleteRestaurantType(removed.getId());
        assertThat(actual.existsById(removed.getId())).isFalse();
        assertThat(actual.existsById(kept.getId())).isTrue();
        assertThat(restaurants.count()).isEqualTo(2);
        assertThat(links()).isEqualTo(2);
    }

    @Test
    void failedDeleteAfterSqlFlushRestoresTypeAndAllItsLinks() {
        var removed = seed("rollback-type", 1);
        var kept = seed("kept-type", 2);
        link("rollback-restaurant", removed, kept);
        var flushed = new java.util.concurrent.atomic.AtomicBoolean();
        doAnswer(
                        call -> {
                            actual.deleteById(removed.getId());
                            actual.flush();
                            flushed.set(true);
                            throw new IllegalStateException(
                                    "Synthetic failure after type/link SQL deletion");
                        })
                .when(rows)
                .deleteById(removed.getId());
        assertThatThrownBy(() -> service.deleteRestaurantType(removed.getId()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(flushed).isTrue();
        assertThat(actual.count()).isEqualTo(2);
        assertThat(restaurants.count()).isOne();
        assertThat(links()).isEqualTo(2);
    }

    @Autowired javax.sql.DataSource dataSource;

    private long links() {
        return new org.springframework.jdbc.core.JdbcTemplate(dataSource)
                .queryForObject("select count(*) from restaurant_restaurant_type", Long.class);
    }

    private void link(String slug, RestaurantType... types) {
        restaurants.saveAndFlush(
                com.eatzy.restaurant.domain.Restaurant.builder()
                        .name(slug)
                        .slug(slug)
                        .restaurantTypes(new java.util.ArrayList<>(List.of(types)))
                        .build());
    }

    private static void as(String role) {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "synthetic-admin",
                                "unused",
                                authorities(role)));
    }

    private RestaurantType seed(String slug, int order) {
        return actual.saveAndFlush(
                RestaurantType.builder().name(slug).slug(slug).displayOrder(order).build());
    }

    @Test
    void createPreservesWireShapeAndDefaultsOrderToZero() throws Exception {
        mvc.perform(
                        post("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"name\":\"Lunch\",\"slug\":\"lunch\",\"image\":\"image.png\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.displayOrder").value(0))
                .andExpect(jsonPath("$.data.slug").value("lunch"))
                .andExpect(jsonPath("$.data.restaurants").doesNotExist());
        assertThat(actual.count()).isOne();
    }

    @Test
    void updateAllowsZeroAndOmissionPreservesIt() throws Exception {
        var row = seed("lunch", 7);
        mvc.perform(
                        put("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"id\":" + row.getId() + ",\"displayOrder\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayOrder").value(0));
        mvc.perform(
                        put("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"id\":"
                                                + row.getId()
                                                + ",\"name\":\"New\",\"slug\":\"lunch\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.slug").value("lunch"));
        assertThat(actual.findById(row.getId()).orElseThrow().getDisplayOrder()).isZero();
    }

    @Test
    void omittedAndNullOrderKeepExistingNonzeroValue() throws Exception {
        var row = seed("dinner", 8);
        for (String extra : List.of("", ",\"displayOrder\":null"))
            mvc.perform(
                            put("/api/v1/restaurant-types")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(
                                            "{\"id\":"
                                                    + row.getId()
                                                    + ",\"image\":\"new.png\""
                                                    + extra
                                                    + "}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.displayOrder").value(8));
    }

    @Test
    void duplicateCreateRetainsControlledBadRequestAndDoesNotInsert() throws Exception {
        seed("lunch", 4);
        mvc.perform(
                        post("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"slug\":\"lunch\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
        assertThat(actual.count()).isOne();
    }

    @Test
    void conflictingUpdateLeavesEveryStoredFieldUntouched() throws Exception {
        var first = seed("first", 7);
        seed("second", 9);
        mvc.perform(
                        put("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"id\":"
                                                + first.getId()
                                                + ",\"slug\":\"second\",\"name\":\"injected\",\"displayOrder\":0}"))
                .andExpect(status().isBadRequest());
        var stored = actual.findById(first.getId()).orElseThrow();
        assertThat(stored.getSlug()).isEqualTo("first");
        assertThat(stored.getName()).isEqualTo("first");
        assertThat(stored.getDisplayOrder()).isEqualTo(7);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "\"\"", "\"   \""})
    void missingOrBlankCreateSlugIsRejectedBeforeWrites(String slug) throws Exception {
        mvc.perform(
                        post("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"slug\":" + slug + "}"))
                .andExpect(status().isBadRequest());
        assertThat(actual.count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void blankUpdateSlugCannotEraseExistingValue(String slug) throws Exception {
        var row = seed("retained", 3);
        mvc.perform(
                        put("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"id\":" + row.getId() + ",\"slug\":\"" + slug + "\"}"))
                .andExpect(status().isBadRequest());
        assertThat(actual.findById(row.getId()).orElseThrow().getSlug()).isEqualTo("retained");
    }

    @Test
    void longestSupportedSlugIsStoredWithoutTruncation() throws Exception {
        String slug = "x".repeat(255);
        mvc.perform(
                        post("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"slug\":\"" + slug + "\",\"displayOrder\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.slug").value(slug));
        assertThat(actual.findAll().get(0).getSlug()).hasSize(255);
    }

    @Test
    void overlongSlugIsRejectedForCreateAndUpdate() throws Exception {
        var row = seed("unchanged", 3);
        String value = "x".repeat(256);
        mvc.perform(
                        post("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"slug\":\"" + value + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        put("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"id\":" + row.getId() + ",\"slug\":\"" + value + "\"}"))
                .andExpect(status().isBadRequest());
        assertThat(actual.findById(row.getId()).orElseThrow().getSlug()).isEqualTo("unchanged");
    }

    @Test
    void suppliedCreateIdAndMissingUpdateIdAreRejected() throws Exception {
        var row = seed("owned", 3);
        mvc.perform(
                        post("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"id\":" + row.getId() + ",\"slug\":\"replace\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        put("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"slug\":\"replace\"}"))
                .andExpect(status().isBadRequest());
        assertThat(actual.findById(row.getId()).orElseThrow().getSlug()).isEqualTo("owned");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CUSTOMER", "DRIVER", "RESTAURANT", "SUPER_ADMIN"})
    void nonAdminCannotWrite(String role) throws Exception {
        var row = seed("private", 3);
        as(role);
        mvc.perform(
                        post("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"slug\":\"new\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(
                        put("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"id\":" + row.getId() + ",\"slug\":\"new\"}"))
                .andExpect(status().isForbidden());
        assertThat(actual.count()).isOne();
    }

    @Test
    void simultaneousCreatesAfterBothPrechecksYieldOneSuccessAndOneConflict() throws Exception {
        gate();
        assertThat(race(null, null)).containsExactlyInAnyOrder(200, 409);
        assertThat(actual.count()).isOne();
        assertThat(actual.findAll().get(0).getSlug()).isEqualTo("raced");
    }

    @Test
    void simultaneousRenamesRollbackEveryFieldOfTheLosingRequest() throws Exception {
        var left = seed("left", 7);
        var right = seed("right", 9);
        gate();
        assertThat(race(left.getId(), right.getId())).containsExactlyInAnyOrder(200, 409);
        assertThat(actual.count()).isEqualTo(2);
        var all = actual.findAll();
        assertThat(all)
                .filteredOn(r -> !r.getSlug().equals("raced"))
                .singleElement()
                .satisfies(
                        loser -> {
                            assertThat(loser.getName()).isEqualTo(loser.getSlug());
                            assertThat(loser.getDisplayOrder())
                                    .isEqualTo(loser.getSlug().equals("left") ? 7 : 9);
                        });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "EATZY_AUDIT_MARIADB", matches = "true")
    void mariaDbCollationRejectsOtherIdsButAllowsOwnCaseVariant() throws Exception {
        var row = seed("Lunch", 0);
        mvc.perform(
                        post("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"slug\":\"lunch\"}"))
                .andExpect(status().isBadRequest());
        assertThat(actual.count()).isOne();
        mvc.perform(
                        put("/api/v1/restaurant-types")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"id\":" + row.getId() + ",\"slug\":\"lunch\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.slug").value("lunch"));
        assertThat(actual.findById(row.getId()).orElseThrow().getSlug()).isEqualTo("lunch");
    }

    private void gate() {
        var barrier = new CyclicBarrier(2);
        doAnswer(
                        call -> {
                            boolean exists = actual.existsBySlug("raced");
                            barrier.await(10, TimeUnit.SECONDS);
                            return exists;
                        })
                .when(rows)
                .existsBySlug("raced");
        doAnswer(
                        call -> {
                            boolean exists =
                                    actual.existsBySlugAndIdNot("raced", call.getArgument(1));
                            barrier.await(10, TimeUnit.SECONDS);
                            return exists;
                        })
                .when(rows)
                .existsBySlugAndIdNot(eq("raced"), anyLong());
    }

    private List<Integer> race(Long first, Long second) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> writeRace(first));
            var b = pool.submit(() -> writeRace(second));
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private int writeRace(Long id) throws Exception {
        as("ADMIN");
        try {
            var request =
                    id == null ? post("/api/v1/restaurant-types") : put("/api/v1/restaurant-types");
            var result =
                    mvc.perform(
                                    request.contentType(MediaType.APPLICATION_JSON)
                                            .content(
                                                    "{"
                                                            + (id == null
                                                                    ? ""
                                                                    : "\"id\":" + id + ",")
                                                            + "\"slug\":\"raced\",\"name\":\"winner\",\"displayOrder\":0}"))
                            .andReturn()
                            .getResponse();
            if (result.getStatus() == 409) {
                assertThat(result.getContentAsString())
                        .doesNotContain(
                                "uk_restaurant_type_slug",
                                "SQL",
                                "insert into",
                                "update restaurant_types");
            }
            return result.getStatus();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    /** A main administrator has every area. */
    private static List<SimpleGrantedAuthority> authorities(String role) {
        var names = new java.util.ArrayList<>(List.of("ROLE_" + role));
        if (role.equals("ADMIN"))
            for (var area : com.eatzy.common.security.AdminArea.values()) names.add(area.authority());
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }
}
