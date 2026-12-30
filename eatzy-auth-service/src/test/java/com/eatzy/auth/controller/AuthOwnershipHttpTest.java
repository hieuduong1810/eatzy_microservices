package com.eatzy.auth.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.eatzy.auth.config.AuthAccess;
import com.eatzy.auth.domain.*;
import com.eatzy.auth.mapper.*;
import com.eatzy.auth.repository.*;
import com.eatzy.auth.service.*;
import com.eatzy.common.exception.GlobalException;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.MethodParameter;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.*;

import java.math.BigDecimal;
import java.net.URI;
import java.util.*;
import java.util.stream.Stream;

/**
 * Real MVC mapping, method security, guards, mappers and profile services; repositories are
 * fixtures. Bearer signature/session validation and the SpringFilter expression parser are separate
 * tests.
 */
@SpringJUnitConfig(AuthOwnershipHttpTest.Config.class)
class AuthOwnershipHttpTest {
    @Configuration
    @EnableMethodSecurity
    @Import({
        UserController.class,
        AddressController.class,
        CustomerProfileController.class,
        DriverProfileController.class,
        DriverReservationController.class,
        DriverKycRevisionController.class,
        AuthAccess.class,
        AddressService.class,
        AddressMapper.class,
        CustomerProfileService.class,
        CustomerProfileMapper.class,
        DriverProfileService.class,
        DriverProfileMapper.class,
        UserMapper.class
    })
    static class Config {
        @Bean
        com.eatzy.auth.repository.UserRepository userRows() {
            return mock(com.eatzy.auth.repository.UserRepository.class);
        }

        @Bean
        DriverGeoProjectionService geoProjection() {
            return mock(DriverGeoProjectionService.class);
        }

        @Bean
        UserService users() {
            return mock(UserService.class);
        }

        @Bean
        AddressRepository addresses() {
            return mock(AddressRepository.class);
        }

        @Bean
        CustomerProfileRepository customers() {
            return mock(CustomerProfileRepository.class);
        }

        @Bean
        DriverProfileRepository drivers() {
            return mock(DriverProfileRepository.class);
        }

        @Bean
        DriverReservationService reservations() {
            return mock(DriverReservationService.class);
        }

        @Bean
        com.eatzy.auth.service.DriverKycRevisionService kycRevisions() {
            return mock(com.eatzy.auth.service.DriverKycRevisionService.class);
        }

        @Bean
        com.eatzy.common.service.RedisGeoService geo() {
            return mock(com.eatzy.common.service.RedisGeoService.class);
        }

        @Bean
        com.eatzy.auth.kafka.AuthMessagePublisher publisher() {
            return mock(com.eatzy.auth.kafka.AuthMessagePublisher.class);
        }
    }

    @Autowired UserController userController;
    @Autowired AddressController addressController;
    @Autowired CustomerProfileController customerController;
    @Autowired DriverProfileController driverController;
    @Autowired DriverReservationController reservationController;
    @Autowired DriverKycRevisionController kycController;
    @Autowired DriverKycRevisionService kyc;
    @Autowired UserService users;
    @Autowired AddressRepository addresses;
    @Autowired CustomerProfileRepository customers;
    @Autowired DriverProfileRepository drivers;
    @Autowired DriverReservationService reservations;
    MockMvc mvc;
    User alice, bob;
    DriverProfile profile;

    @BeforeEach
    void setup() throws Exception {
        reset(users, addresses, customers, drivers, reservations, kyc);
        alice =
                User.builder()
                        .id(1L)
                        .email("alice@example.test")
                        .password("NEVER_RETURN_PASSWORD")
                        .refreshToken("NEVER_RETURN_REFRESH")
                        .name("Alice")
                        .isActive(true)
                        .build();
        bob = User.builder().id(2L).email("bob@example.test").name("Bob").isActive(true).build();
        when(users.updateCurrentPersonalDetails(any(User.class))).thenReturn(alice);
        when(users.getUserById(1L)).thenReturn(alice);
        when(users.getUserById(2L)).thenReturn(bob);
        when(users.handleGetUserByUsername(alice.getEmail())).thenReturn(alice);
        when(users.handleGetUserByUsername(bob.getEmail())).thenReturn(bob);
        var home =
                Address.builder()
                        .id(11L)
                        .customer(alice)
                        .addressLine("Alice's home")
                        .label("Home")
                        .build();
        when(addresses.findById(11L)).thenReturn(Optional.of(home));
        when(addresses.findByIdAndCustomerId(11L, 1L)).thenReturn(Optional.of(home));
        when(addresses.findLockedByIdAndCustomerId(11L, 1L)).thenReturn(Optional.of(home));
        when(addresses.findByCustomerId(1L)).thenReturn(List.of(home));
        when(addresses.save(any(Address.class))).thenAnswer(call -> call.getArgument(0));
        var customer =
                CustomerProfile.builder().id(111L).user(alice).hometown("Private hometown").build();
        when(customers.findByUserId(1L)).thenReturn(Optional.of(customer));
        when(customers.save(any(CustomerProfile.class))).thenAnswer(call -> call.getArgument(0));
        profile =
                DriverProfile.builder()
                        .id(33L)
                        .user(alice)
                        .status("OFFLINE")
                        .codLimit(BigDecimal.ZERO)
                        .completedTrips(0)
                        .averageRating(BigDecimal.ZERO)
                        .nationalIdNumber("PRIVATE_KYC")
                        .build();
        when(drivers.findOwnerIdById(33L)).thenReturn(Optional.of(1L));
        when(drivers.findOwnerIdById(44L)).thenReturn(Optional.of(2L));
        when(drivers.findById(33L)).thenReturn(Optional.of(profile));
        when(drivers.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(drivers.findLockedById(33L)).thenReturn(Optional.of(profile));
        when(drivers.save(any(DriverProfile.class))).thenAnswer(call -> call.getArgument(0));
        mvc =
                MockMvcBuilders.standaloneSetup(
                                userController,
                                addressController,
                                customerController,
                                driverController,
                                reservationController,
                                kycController)
                        .setControllerAdvice(
                                new GlobalException(),
                                new com.eatzy.common.config.FormatRestResponse())
                        .setMessageConverters(
                                new org.springframework.http.converter.json
                                        .MappingJackson2HttpMessageConverter(
                                        new com.fasterxml.jackson.databind.ObjectMapper()
                                                .findAndRegisterModules()))
                        .setCustomArgumentResolvers(
                                new PageableHandlerMethodArgumentResolver(),
                                new HandlerMethodArgumentResolver() {
                                    public boolean supportsParameter(MethodParameter parameter) {
                                        return Specification.class.isAssignableFrom(
                                                parameter.getParameterType());
                                    }

                                    public Object resolveArgument(
                                            MethodParameter parameter,
                                            ModelAndViewContainer container,
                                            NativeWebRequest request,
                                            WebDataBinderFactory factory) {
                                        return null;
                                    }
                                })
                        .build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    static Stream<Arguments> restrictedRoutes() {
        List<String[]> routes =
                List.of(
                        new String[] {"POST", "/addresses", "{}"},
                        new String[] {"PUT", "/addresses", "{\"id\":11}"},
                        new String[] {"GET", "/addresses", ""},
                        new String[] {"GET", "/addresses/11", ""},
                        new String[] {"GET", "/addresses/customer/2", ""},
                        new String[] {"DELETE", "/addresses/11", ""},
                        new String[] {"POST", "/customer-profiles", "{}"},
                        new String[] {"PUT", "/customer-profiles", "{\"id\":111}"},
                        new String[] {"GET", "/customer-profiles", ""},
                        new String[] {"GET", "/customer-profiles/111", ""},
                        new String[] {"GET", "/customer-profiles/user/2", ""},
                        new String[] {"DELETE", "/customer-profiles/111", ""},
                        new String[] {"GET", "/users", ""},
                        new String[] {"GET", "/users/2", ""},
                        new String[] {"GET", "/users/email/bob@example.test", ""},
                        new String[] {"PUT", "/users", "{\"id\":2}"},
                        new String[] {"DELETE", "/users/2", ""},
                        new String[] {"PUT", "/users/2/active?isActive=false", ""},
                        new String[] {"GET", "/users/role/ADMIN", ""},
                        new String[] {"GET", "/driver-profiles", ""},
                        new String[] {"GET", "/driver-profiles/44", ""},
                        new String[] {"GET", "/driver-profiles/user/2", ""},
                        new String[] {"PUT", "/driver-profiles", "{\"id\":44}"},
                        new String[] {"DELETE", "/driver-profiles/33", ""},
                        new String[] {"GET", "/driver-profiles/internal/user/2", ""},
                        new String[] {"PUT", "/driver-profiles/user/2/status?status=AVAILABLE", ""},
                        new String[] {
                            "PUT", "/driver-profiles/user/2/increment-completed-trips", ""
                        },
                        new String[] {"POST", "/driver-profiles/validate-drivers", "[1,2]"},
                        new String[] {
                            "GET", "/driver-profiles/internal/count?status=AVAILABLE", ""
                        },
                        new String[] {
                            "PUT", "/driver-profiles/internal/2/reservation?orderId=9", ""
                        },
                        new String[] {
                            "DELETE", "/driver-profiles/internal/2/reservation?orderId=9", ""
                        },
                        new String[] {
                            "PUT", "/driver-profiles/internal/2/completed-trip?orderId=9", ""
                        });
        return Stream.of("CUSTOMER", "DRIVER", "RESTAURANT")
                .flatMap(
                        role ->
                                routes.stream()
                                        .map(
                                                route ->
                                                        Arguments.of(
                                                                role, route[0], route[1],
                                                                route[2])));
    }

    @ParameterizedTest
    @MethodSource("restrictedRoutes")
    void ordinaryRolesCannotUseAdminCrossUserOrInternalRoutes(
            String role, String method, String path, String body) throws Exception {
        as(role);
        mvc.perform(
                        request(HttpMethod.valueOf(method), URI.create("/api/v1" + path))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isForbidden());
        verifyNoInteractions(users, addresses, customers, reservations);
        verify(drivers, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CUSTOMER", "DRIVER", "RESTAURANT"})
    void selfUserLookupRetainsDtoAndDoesNotExposeCredentials(String role) throws Exception {
        as(role);
        var response =
                mvc.perform(get("/api/v1/users/1"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.id").value(1))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(response)
                .doesNotContain("NEVER_RETURN_PASSWORD", "NEVER_RETURN_REFRESH", "PRIVATE_KYC");
        mvc.perform(get("/api/v1/users/email/alice@example.test")).andExpect(status().isOk());
    }

    @Test
    void selfAddressAndCustomerProfileIgnoreInjectedOwnerAndRecordId() throws Exception {
        as("CUSTOMER");
        mvc.perform(
                        post("/api/v1/addresses/me")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"addressLine\":\"New home\",\"customer\":{\"id\":2}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.customer.id").value(1));
        mvc.perform(
                        put("/api/v1/addresses/me/11")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"id\":22,\"customer\":{\"id\":2},\"label\":\"Work\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(11))
                .andExpect(jsonPath("$.data.customer.id").value(1));
        mvc.perform(
                        put("/api/v1/customer-profile/me")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"id\":222,\"user\":{\"id\":2},\"hometown\":\"New"
                                                + " hometown\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(111))
                .andExpect(jsonPath("$.data.user.id").value(1));
    }

    static Stream<Arguments> serverFields() {
        return Stream.of("DRIVER", "ADMIN")
                .flatMap(
                        role ->
                                Stream.of(
                                                "codLimit",
                                                "completedTrips",
                                                "averageRating",
                                                "status",
                                                "reservedOrderId",
                                                "national_id_status",
                                                "profile_photo_status",
                                                "driver_license_status",
                                                "bank_account_status",
                                                "vehicle_registration_status",
                                                "vehicle_insurance_status",
                                                "vehicle_photo_status",
                                                "criminal_record_status",
                                                "national_id_rejection_reason",
                                                "profile_photo_rejection_reason",
                                                "driver_license_rejection_reason",
                                                "bank_account_rejection_reason",
                                                "vehicle_registration_rejection_reason",
                                                "vehicle_insurance_rejection_reason",
                                                "vehicle_photo_rejection_reason",
                                                "criminal_record_rejection_reason")
                                        .map(field -> Arguments.of(role, field)));
    }

    @ParameterizedTest
    @MethodSource("serverFields")
    void serverOwnedFieldsRequireAdministrator(String role, String field) throws Exception {
        as(role);
        String value =
                field.equals("status")
                        ? "\"AVAILABLE\""
                        : field.endsWith("status")
                                ? "\"APPROVED\""
                                : field.endsWith("reason") ? "\"Administrator note\"" : "10";
        mvc.perform(
                        put("/api/v1/driver-profiles")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"id\":33,\"" + field + "\":" + value + "}"))
                .andExpect(status().is(role.equals("ADMIN") ? 200 : 403));
        if (role.equals("ADMIN")) verify(drivers).save(any());
        else verify(drivers, never()).save(any());
    }

    @Test
    void driverCreateResetsPrivilegedMetadataAndRejectsAnotherOwner() throws Exception {
        as("DRIVER");
        mvc.perform(
                        post("/api/v1/driver-profiles")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"user\":{\"id\":2},\"codLimit\":1000}"))
                .andExpect(status().isForbidden());
        mvc.perform(
                        post("/api/v1/driver-profiles")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"user\":{\"id\":1},\"codLimit\":1000,\"status\":\"AVAILABLE\",\"national_id_status\":\"APPROVED\",\"national_id_rejection_reason\":\"Forged\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.codLimit").value(0))
                .andExpect(jsonPath("$.data.status").value("OFFLINE"))
                .andExpect(jsonPath("$.data.national_id_status").value("PENDING"));
        var saved = org.mockito.ArgumentCaptor.forClass(DriverProfile.class);
        verify(drivers).save(saved.capture());
        assertThat(saved.getValue().getNationalIdRejectionReason()).isNull();
    }

    @Test
    void administratorAndInternalOrderKeepTheirAuthorizedOperations() throws Exception {
        as("ADMIN");
        mvc.perform(get("/api/v1/users/2")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/addresses/11")).andExpect(status().isOk());
        mvc.perform(
                        put("/api/v1/driver-profiles")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"id\":33,\"national_id_status\":\"APPROVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.national_id_status").value("APPROVED"));
        as("INTERNAL_ORDER");
        when(reservations.reserve(2L, 9L)).thenReturn(true);
        mvc.perform(put("/api/v1/driver-profiles/internal/2/reservation?orderId=9"))
                .andExpect(status().isOk());
        verify(reservations).reserve(2L, 9L);
    }

    static Stream<Arguments> revisionAccess() {
        return Stream.of("DRIVER", "CUSTOMER", "RESTAURANT", "ADMIN", "INTERNAL_ORDER")
                .flatMap(
                        role ->
                                Stream.of(
                                        Arguments.of(
                                                role,
                                                "POST",
                                                "/driver-profiles/33/kyc-revisions",
                                                role.equals("DRIVER") || role.equals("ADMIN")),
                                        Arguments.of(
                                                role,
                                                "POST",
                                                "/driver-profiles/44/kyc-revisions",
                                                role.equals("ADMIN")),
                                        Arguments.of(
                                                role,
                                                "GET",
                                                "/driver-profiles/33/kyc-revisions",
                                                true),
                                        Arguments.of(
                                                role,
                                                "GET",
                                                "/driver-profiles/44/kyc-revisions",
                                                role.equals("ADMIN")),
                                        Arguments.of(
                                                role,
                                                "GET",
                                                "/driver-kyc-revisions/pending",
                                                role.equals("ADMIN")),
                                        Arguments.of(
                                                role,
                                                "POST",
                                                "/driver-profiles/33/kyc-revisions/5/review",
                                                role.equals("ADMIN"))));
    }

    @ParameterizedTest
    @MethodSource("revisionAccess")
    void revisionRoutesEnforceOwnerAndReviewerBoundaries(
            String role, String method, String path, boolean allowed) throws Exception {
        as(role);
        when(drivers.findById(44L))
                .thenReturn(Optional.of(DriverProfile.builder().id(44L).user(bob).build()));
        var page = new com.eatzy.common.dto.ResultPaginationDTO();
        page.setResult(List.of());
        when(kyc.history(anyLong(), any())).thenReturn(page);
        when(kyc.pending(any())).thenReturn(page);
        mvc.perform(
                        request(HttpMethod.valueOf(method), URI.create("/api/v1" + path))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        path.endsWith("/review")
                                                ? "{\"expectedVersion\":0,\"decision\":\"APPROVE\"}"
                                                : "{\"baseRevisionNumber\":0,\"expectedVersion\":0,\"documents\":{\"vehicle_brand\":\"Test\"}}"))
                .andExpect(status().is(allowed ? 200 : 403));
        if (!allowed) verifyNoInteractions(kyc);
        else if (path.endsWith("/review"))
            verify(kyc)
                    .review(
                            eq(33L),
                            eq(5L),
                            argThat(
                                    r ->
                                            r.expectedVersion() == 0L
                                                    && r.decision().equals("APPROVE")));
        else if (method.equals("POST"))
            verify(kyc)
                    .submit(
                            anyLong(),
                            argThat(
                                    r ->
                                            r.baseRevisionNumber() == 0L
                                                    && r.documents()
                                                            .path("vehicle_brand")
                                                            .asText()
                                                            .equals("Test")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/driver-profiles/user/1/status?status=AVAILABLE",
                "/driver-profiles/user/1/increment-completed-trips"
            })
    void legacyInternalMutationsCannotBypassOrderScopedIdempotency(String route) throws Exception {
        as("INTERNAL_ORDER");
        mvc.perform(put("/api/v1" + route))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").isNotEmpty());
        verify(drivers, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"INTERNAL_ORDER", "INTERNAL_PAYMENT", "INTERNAL_COMMUNICATION"})
    void authorizedInternalDriverLookupExcludesIdentityAndBankDocuments(String role)
            throws Exception {
        as(role);
        String body =
                mvc.perform(get("/api/v1/driver-profiles/internal/user/1"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.id").value(33))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(body)
                .doesNotContain(
                        "PRIVATE_KYC",
                        "national_id",
                        "bank_account",
                        "criminal_record",
                        "driver_license");
        var fields =
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .readTree(body)
                        .path("data")
                        .fieldNames();
        var names = new ArrayList<String>();
        fields.forEachRemaining(names::add);
        assertThat(names)
                .containsExactlyInAnyOrder(
                        "id",
                        "userId",
                        "isActive",
                        "status",
                        "kycEligible",
                        "autoAccept",
                        "currentLatitude",
                        "currentLongitude",
                        "averageRating",
                        "completedTrips",
                        "vehicle_type",
                        "vehicle_license_plate",
                        "vehicleDetails",
                        "profile_photo");
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRIVER", "CUSTOMER", "RESTAURANT", "ADMIN"})
    void ownerOrAdministratorCanStillReadThePrivateDriverDocumentDto(String role) throws Exception {
        as(role);
        for (String path : List.of("/driver-profiles/33", "/driver-profiles/user/1"))
            mvc.perform(get("/api/v1" + path))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.national_id_number").value("PRIVATE_KYC"));
    }

    private void as(String role) {
        var jwt =
                Jwt.withTokenValue("fixture-only")
                        .header("alg", "RS256")
                        .subject(alice.getEmail())
                        .claim("user", Map.of("id", 1L))
                        .build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt, authorities(role)));
    }

    static Stream<Arguments> adminCreateIds() {
        return Stream.of(
                Arguments.of("/addresses", "{\"id\":11,\"customer\":{\"id\":1}}"),
                Arguments.of("/customer-profiles", "{\"id\":111,\"user\":{\"id\":1}}"),
                Arguments.of("/driver-profiles", "{\"id\":33,\"user\":{\"id\":1}}"));
    }

    @ParameterizedTest
    @MethodSource("adminCreateIds")
    void evenAdministratorCreateCannotMergeAnExistingProfileOrAddressId(String path, String body)
            throws Exception {
        as("ADMIN");
        mvc.perform(post("/api/v1" + path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                                "$.message", org.hamcrest.Matchers.containsString("ID")));
        verify(addresses, never()).save(any());
        verify(customers, never()).save(any());
        verify(drivers, never()).save(any());
    }

    /** A main administrator has every area. */
    private static List<SimpleGrantedAuthority> authorities(String role) {
        var names = new java.util.ArrayList<>(List.of("ROLE_" + role));
        if (role.equals("ADMIN"))
            for (var area : com.eatzy.common.security.AdminArea.values()) names.add(area.authority());
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }

    @Autowired com.eatzy.auth.repository.UserRepository userRows;

    private void asAdminOf(com.eatzy.common.security.AdminArea area) {
        as("ADMIN");
        var jwt = ((JwtAuthenticationToken) SecurityContextHolder.getContext().getAuthentication()).getToken();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(
                                jwt,
                                List.of(
                                        new SimpleGrantedAuthority("ROLE_ADMIN"),
                                        new SimpleGrantedAuthority(area.authority()))));
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"STORES,RESTAURANT", "DRIVERS,DRIVER", "CUSTOMERS,CUSTOMER"})
    void anAdministratorLocksOnlyTheAccountsTheyLookAfter(
            com.eatzy.common.security.AdminArea area, String own) throws Exception {
        asAdminOf(area);
        for (String role : List.of("RESTAURANT", "DRIVER", "CUSTOMER", "ADMIN")) {
            when(userRows.findRoleNameById(2L)).thenReturn(Optional.of(role));
            int expected = role.equals(own) ? 200 : 403;
            mvc.perform(put("/api/v1/users/2/active?isActive=false")).andExpect(status().is(expected));
            mvc.perform(remove("/api/v1/users/2")).andExpect(status().is(expected));
            mvc.perform(get("/api/v1/users/2")).andExpect(status().is(expected));
        }
    }

    @Test
    void evenAMainAdministratorLocksAdministratorsOnlyOnTheirOwnPage() throws Exception {
        as("ADMIN");
        when(userRows.findRoleNameById(2L)).thenReturn(Optional.of("ADMIN"));
        mvc.perform(put("/api/v1/users/2/active?isActive=false")).andExpect(status().isForbidden());
        mvc.perform(remove("/api/v1/users/2")).andExpect(status().isForbidden());
    }

    @Test
    void anotherAreaDoesNotOpenDriversOrAddresses() throws Exception {
        asAdminOf(com.eatzy.common.security.AdminArea.FINANCE);
        for (String path : List.of("/driver-profiles", "/driver-profiles/44", "/driver-kyc-revisions/pending", "/addresses/11"))
            mvc.perform(get("/api/v1" + path)).andExpect(status().isForbidden());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder remove(String path) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path);
    }
}
