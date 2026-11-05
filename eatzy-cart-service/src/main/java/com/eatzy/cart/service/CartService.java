package com.eatzy.cart.service;

import com.eatzy.cart.designpattern.adapter.RestaurantServiceClient;
import com.eatzy.cart.domain.Cart;
import com.eatzy.cart.dto.req.ReqCartDTO;
import com.eatzy.cart.dto.res.ResCartDTO;
import com.eatzy.cart.mapper.CartMapper;
import com.eatzy.cart.repository.CartRepository;
import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.exception.PermissionException;
import com.eatzy.common.util.SecurityUtils;

import feign.FeignException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class CartService {

    private final CartRepository cartRepository;
    private final CartMapper cartMapper;
    private final RestaurantServiceClient restaurantServiceClient;
    private final CartWriteCommands writes;
    private final CartReadBatchReader reads;

    public List<ResCartDTO> getCartsByCustomerId(Long customerId)
            throws IdInvalidException, PermissionException {
        if (!SecurityUtils.getCurrentUserId().equals(customerId)) {
            throw new PermissionException("You do not have permission to access these carts");
        }
        return cartMapper.convertBatch(reads.list(customerId));
    }

    public ResCartDTO getCartById(Long id) throws IdInvalidException, PermissionException {
        Long customer = SecurityUtils.getCurrentUserId();
        var owner = cartRepository.ownerId(id);
        if (owner.isPresent() && !customer.equals(owner.get()))
            throw new PermissionException("You do not have permission to access this cart");
        return owner.isEmpty() ? null : cartMapper.convertToResCartDTO(reads.detail(id, customer));
    }

    public List<ResCartDTO> getMyCarts() throws IdInvalidException {
        return cartMapper.convertBatch(reads.list(SecurityUtils.getCurrentUserId()));
    }

    public ResultPaginationDTO getAllCarts(Specification<Cart> spec, Pageable pageable)
            throws IdInvalidException {
        Long customer = SecurityUtils.getCurrentUserId();
        Specification<Cart> owner = (root, q, cb) -> cb.equal(root.get("customerId"), customer);
        var page = reads.page(spec == null ? owner : owner.and(spec), pageable);
        var dto = new ResultPaginationDTO();
        var meta = new ResultPaginationDTO.Meta();
        meta.setPage(page.pageable().getPageNumber() + 1);
        meta.setPageSize(page.pageable().getPageSize());
        meta.setTotal(page.total());
        meta.setPages(page.pages());
        dto.setMeta(meta);
        dto.setResult(cartMapper.convertBatch(page.carts()));
        return dto;
    }

    @Transactional
    public void deleteCart(Long id) throws IdInvalidException, PermissionException {
        Long customerId = SecurityUtils.getCurrentUserId();
        Optional<Cart> cart = cartRepository.findById(id);
        if (cart.isPresent()) {
            requireOwner(cart.get(), customerId);
            cartRepository.delete(cart.get());
        }
    }

    private void requireOwner(Cart cart, Long customerId) throws PermissionException {
        if (!customerId.equals(cart.getCustomerId())) {
            throw new PermissionException("You do not have permission to access this cart");
        }
    }

    @Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResCartDTO saveOrUpdateCart(ReqCartDTO reqCartDTO)
            throws com.eatzy.common.exception.IdInvalidException {
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isActualTransactionActive())
            throw new IllegalStateException(
                    "Cart response/quote must run outside SQL transactions");
        if (reqCartDTO.getRestaurant() == null
                || (reqCartDTO.getRestaurant().getId() == null
                        || reqCartDTO.getRestaurant().getId() <= 0)) {
            throw new IllegalArgumentException("Restaurant ID is required");
        }

        Long customerId = SecurityUtils.getCurrentUserId();

        Long restaurantId = reqCartDTO.getRestaurant().getId();

        // Validate the complete replacement before clearing managed rows. The remote source
        // checks membership, stock and choice limits and supplies the prices used below.
        java.util.Map<String, Object> quote = null;
        if (reqCartDTO.getCartItems() != null && !reqCartDTO.getCartItems().isEmpty()) {
            if (reqCartDTO.getCartItems().size() > 100)
                throw new IdInvalidException("Too many cart items");
            java.util.List<java.util.Map<String, Object>> items = new java.util.ArrayList<>();
            for (var item : reqCartDTO.getCartItems()) {
                if (item == null
                        || item.getDish() == null
                        || (item.getDish().getId() == null || item.getDish().getId() <= 0)
                        || item.getQuantity() == null
                        || item.getQuantity() < 1
                        || item.getQuantity() > 100)
                    throw new IdInvalidException(
                            "Each cart item requires a dish and quantity from 1 to 100");
                java.util.List<Long> options = new java.util.ArrayList<>();
                if (item.getCartItemOptions() != null) {
                    if (item.getCartItemOptions().size() > 30)
                        throw new IdInvalidException("Too many menu options");
                    for (var option : item.getCartItemOptions()) {
                        if (option == null
                                || option.getMenuOption() == null
                                || (option.getMenuOption().getId() == null
                                        || option.getMenuOption().getId() <= 0))
                            throw new IdInvalidException("Menu option is required");
                        options.add(option.getMenuOption().getId());
                    }
                }
                if (new java.util.HashSet<>(options).size() != options.size())
                    throw new IdInvalidException("Duplicate menu option");
                items.add(
                        java.util.Map.of(
                                "dishId",
                                item.getDish().getId(),
                                "quantity",
                                item.getQuantity(),
                                "menuOptionIds",
                                options));
            }
            quote = restaurantServiceClient.quote(restaurantId, java.util.Map.of("items", items));
            CartQuoteValidation.requireComplete(reqCartDTO, quote);
        }

        if (reqCartDTO.getCartItems() == null || reqCartDTO.getCartItems().isEmpty()) {
            writes.replace(customerId, restaurantId, reqCartDTO, List.of());
            return null;
        }
        java.util.Map<String, Object> restaurant = null;
        java.util.List<Long> typeIds = new java.util.ArrayList<>();
        try {
            restaurant = restaurantServiceClient.getRestaurantById(restaurantId);
            if (restaurant != null
                    && restaurant.get("restaurantTypes") instanceof java.util.List<?> types) {
                for (Object raw : types)
                    if (raw instanceof java.util.Map<?, ?> type && type.get("id") != null)
                        typeIds.add(
                                new java.math.BigDecimal(type.get("id").toString())
                                        .longValueExact());
            }
        } catch (FeignException unavailable) {
            /* scoring tags are optional; retain the durable action */
        }
        var saved = writes.replace(customerId, restaurantId, reqCartDTO, List.copyOf(typeIds));
        return cartMapper.convertQuotedCart(saved, quote, restaurant);
    }
}
