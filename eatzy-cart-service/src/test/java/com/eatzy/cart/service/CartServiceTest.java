package com.eatzy.cart.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.eatzy.cart.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.cart.domain.Cart;
import com.eatzy.cart.dto.req.ReqCartDTO;
import com.eatzy.cart.dto.res.ResCartDTO;
import com.eatzy.cart.kafka.CartEventProducer;
import com.eatzy.cart.mapper.CartMapper;
import com.eatzy.cart.repository.CartRepository;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.exception.PermissionException;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    @Mock private CartRepository cartRepository;
    @Mock private CartMapper cartMapper;
    @Mock private CartEventProducer cartEventProducer;
    @Mock private RestaurantServiceClient restaurantServiceClient;

    private CartService cartService;
    @Mock private CartReadBatchReader reads;

    @org.junit.jupiter.api.BeforeEach
    void commandFixture() {
        cartService =
                new CartService(
                        cartRepository,
                        cartMapper,
                        restaurantServiceClient,
                        new CartWriteCommands(cartRepository, cartEventProducer),
                        reads);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(Long customerId) {
        Jwt jwt =
                new Jwt(
                        "token",
                        Instant.now(),
                        Instant.now().plusSeconds(3600),
                        Map.of("alg", "none"),
                        Map.of("user", Map.of("id", customerId)));
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(jwt, "n/a", List.of()));
    }

    @Test
    void getCartById_rejectsAnotherCustomersCartBeforeMapping() {
        authenticate(42L);
        when(cartRepository.ownerId(1L)).thenReturn(Optional.of(99L));

        assertThatThrownBy(() -> cartService.getCartById(1L))
                .isInstanceOf(PermissionException.class);
        verifyNoInteractions(cartMapper, restaurantServiceClient);
    }

    @Test
    void getCartById_returnsOwnedCart() throws Exception {
        authenticate(42L);
        Cart cart = Cart.builder().id(1L).customerId(42L).build();
        ResCartDTO expected = ResCartDTO.builder().id(1L).build();
        when(cartRepository.ownerId(1L)).thenReturn(Optional.of(42L));
        when(reads.detail(1L, 42L)).thenReturn(cart);
        when(cartMapper.convertToResCartDTO(cart)).thenReturn(expected);

        assertThat(cartService.getCartById(1L)).isSameAs(expected);
    }

    @Test
    void getCartById_preservesMissingCartResponse() throws Exception {
        authenticate(42L);
        when(cartRepository.ownerId(1L)).thenReturn(Optional.empty());

        assertThat(cartService.getCartById(1L)).isNull();
        verifyNoInteractions(cartMapper);
    }

    @Test
    void deleteCart_rejectsAnotherCustomersCart() {
        authenticate(42L);
        when(cartRepository.findById(1L))
                .thenReturn(Optional.of(Cart.builder().id(1L).customerId(99L).build()));

        assertThatThrownBy(() -> cartService.deleteCart(1L))
                .isInstanceOf(PermissionException.class);
        verify(cartRepository, never()).delete(any(Cart.class));
        verify(cartRepository, never()).deleteById(anyLong());
    }

    @Test
    void deleteCart_deletesOwnedCart() throws Exception {
        authenticate(42L);
        Cart cart = Cart.builder().id(1L).customerId(42L).build();
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));

        cartService.deleteCart(1L);

        verify(cartRepository).delete(cart);
    }

    @Test
    void getCartsByCustomerId_rejectsAnotherCustomerBeforeQuerying() {
        authenticate(42L);

        assertThatThrownBy(() -> cartService.getCartsByCustomerId(99L))
                .isInstanceOf(PermissionException.class);
        verifyNoInteractions(cartRepository, cartMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void getAllCarts_intersectsClientFilterWithAuthenticatedCustomer() throws Exception {
        authenticate(42L);
        PageRequest pageable = PageRequest.of(0, 20);
        Specification<Cart> clientFilter = mock(Specification.class);
        Root<Cart> root = mock(Root.class);
        CriteriaBuilder builder = mock(CriteriaBuilder.class);
        Path<Object> customerPath = mock(Path.class);
        Predicate ownerPredicate = mock(Predicate.class);
        Predicate requestedPredicate = mock(Predicate.class);
        Predicate combinedPredicate = mock(Predicate.class);
        when(root.get("customerId")).thenReturn(customerPath);
        when(builder.equal(customerPath, 42L)).thenReturn(ownerPredicate);
        when(clientFilter.toPredicate(root, null, builder)).thenReturn(requestedPredicate);
        when(builder.and(ownerPredicate, requestedPredicate)).thenReturn(combinedPredicate);
        when(reads.page(any(Specification.class), eq(pageable)))
                .thenReturn(new CartReadBatchReader.PageBatch(List.of(), pageable, 0, 0));

        cartService.getAllCarts(clientFilter, pageable);

        ArgumentCaptor<Specification<Cart>> filter = ArgumentCaptor.forClass(Specification.class);
        verify(reads).page(filter.capture(), eq(pageable));
        assertThat(filter.getValue().toPredicate(root, null, builder)).isSameAs(combinedPredicate);
    }

    @Test
    void readsRequireAuthenticatedCustomerBeforeQuerying() {
        assertThatThrownBy(() -> cartService.getCartById(1L))
                .isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> cartService.getAllCarts(null, PageRequest.of(0, 20)))
                .isInstanceOf(IdInvalidException.class);
        assertThatThrownBy(() -> cartService.deleteCart(1L)).isInstanceOf(IdInvalidException.class);
        verifyNoInteractions(cartRepository, cartMapper);
    }

    @Test
    void saveOrUpdateCart_createsCartAndPublishesEvent_withRestaurantTypes() throws Exception {
        // prepare security context
        Jwt jwt =
                new Jwt(
                        "token",
                        Instant.now(),
                        Instant.now().plusSeconds(3600),
                        Map.of("alg", "none"),
                        Map.of("user", Map.of("id", 42)));
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(jwt, "n/a", List.of());
        SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(auth);
        SecurityContextHolder.setContext(securityContext);

        ReqCartDTO req =
                ReqCartDTO.builder()
                        .restaurant(new ReqCartDTO.Restaurant(100L))
                        .cartItems(
                                List.of(
                                        ReqCartDTO.CartItem.builder()
                                                .dish(new ReqCartDTO.CartItem.Dish(555L))
                                                .quantity(2)
                                                .build()))
                        .build();

        when(restaurantServiceClient.quote(eq(100L), anyMap()))
                .thenReturn(
                        Map.of(
                                "items",
                                List.of(
                                        Map.of(
                                                "dishId",
                                                555L,
                                                "quantity",
                                                2,
                                                "price",
                                                10,
                                                "options",
                                                List.of())),
                                "totalAmount",
                                20));
        when(cartRepository.findByCustomerIdAndRestaurantId(42L, 100L))
                .thenReturn(java.util.Optional.empty());

        // simulate save returns Cart with id
        when(cartRepository.saveAndFlush(any(Cart.class))).thenAnswer(inv -> inv.getArgument(0));

        ResCartDTO expected = ResCartDTO.builder().id(1L).build();
        when(cartMapper.convertQuotedCart(any(), anyMap(), any())).thenReturn(expected);

        // restaurant service returns restaurantTypes
        when(restaurantServiceClient.getRestaurantById(100L))
                .thenReturn(Map.of("restaurantTypes", List.of(Map.of("id", 7))));

        ResCartDTO result = cartService.saveOrUpdateCart(req);

        assertThat(result).isEqualTo(expected);
        verify(cartEventProducer, times(1)).publishItemAddedEvent(eq(42L), eq(100L), anyList());
    }

    @Test
    void saveOrUpdateCart_whenRestaurantServiceReturnsNull_publishesEventWithEmptyTypes()
            throws Exception {
        Jwt jwt =
                new Jwt(
                        "token",
                        Instant.now(),
                        Instant.now().plusSeconds(3600),
                        Map.of("alg", "none"),
                        Map.of("user", Map.of("id", 99)));
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(jwt, "n/a", List.of());
        SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(auth);
        SecurityContextHolder.setContext(securityContext);

        ReqCartDTO req =
                ReqCartDTO.builder()
                        .restaurant(new ReqCartDTO.Restaurant(200L))
                        .cartItems(
                                List.of(
                                        ReqCartDTO.CartItem.builder()
                                                .dish(new ReqCartDTO.CartItem.Dish(777L))
                                                .quantity(1)
                                                .build()))
                        .build();

        when(restaurantServiceClient.quote(eq(200L), anyMap()))
                .thenReturn(
                        Map.of(
                                "items",
                                List.of(
                                        Map.of(
                                                "dishId",
                                                777L,
                                                "quantity",
                                                1,
                                                "price",
                                                10,
                                                "options",
                                                List.of())),
                                "totalAmount",
                                10));
        when(cartRepository.findByCustomerIdAndRestaurantId(99L, 200L))
                .thenReturn(java.util.Optional.empty());
        when(cartRepository.saveAndFlush(any(Cart.class))).thenAnswer(inv -> inv.getArgument(0));
        when(cartMapper.convertQuotedCart(any(), anyMap(), any()))
                .thenReturn(ResCartDTO.builder().id(2L).build());
        when(restaurantServiceClient.getRestaurantById(200L)).thenReturn(null);

        ResCartDTO result = cartService.saveOrUpdateCart(req);

        assertThat(result).isNotNull();
        verify(cartEventProducer, times(1))
                .publishItemAddedEvent(eq(99L), eq(200L), eq(java.util.Collections.emptyList()));
    }
}
