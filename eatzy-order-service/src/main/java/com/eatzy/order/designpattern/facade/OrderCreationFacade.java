package com.eatzy.order.designpattern.facade;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.order.designpattern.adapter.PaymentServiceClient;
import com.eatzy.order.designpattern.context.OrderCreationContext;
import com.eatzy.order.designpattern.cor.*;
import com.eatzy.order.domain.Order;
import com.eatzy.order.dto.request.ReqOrderDTO;
import com.eatzy.order.dto.response.ResOrderDTO;
import com.eatzy.order.mapper.OrderMapper;
import com.eatzy.order.service.OrderSagaService;
import com.eatzy.order.service.OrderSnapshotReader;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Service
public class OrderCreationFacade {
    private final CustomerValidationHandler validation;
    private final PaymentServiceClient payment;
    private final OrderSagaService saga;
    private final OrderSnapshotReader reader;
    private final OrderMapper mapper;
    private final ObjectMapper json;

    public OrderCreationFacade(
            CustomerValidationHandler customer,
            RestaurantValidationHandler restaurant,
            DeliveryFeeValidationHandler delivery,
            OrderItemsValidationHandler items,
            PaymentServiceClient payment,
            OrderSagaService saga,
            OrderSnapshotReader reader,
            OrderMapper mapper,
            ObjectMapper json) {
        this.validation = customer;
        this.payment = payment;
        this.saga = saga;
        this.reader = reader;
        this.mapper = mapper;
        this.json = json;
        customer.setNext(restaurant).setNext(delivery).setNext(items);
    }

    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResOrderDTO createOrder(ReqOrderDTO request, String ip, String baseUrl)
            throws IdInvalidException {
        return createOrder(request, ip, baseUrl, UUID.randomUUID().toString());
    }

    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ResOrderDTO createOrder(ReqOrderDTO request, String ip, String baseUrl, String key)
            throws IdInvalidException {
        try {
            return createWithDependencies(request, ip, baseUrl, key);
        } catch (feign.RetryableException unavailable) {
            // Identity and pricing must succeed before any durable intent is created.
            // Do not expose the remote URL, credential-bearing headers or connection cause.
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Required order service is unavailable; retry later");
        }
    }

    private ResOrderDTO createWithDependencies(
            ReqOrderDTO request, String ip, String baseUrl, String key) throws IdInvalidException {
        if (key == null || !key.matches("[A-Za-z0-9_-]{16,100}"))
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Idempotency-Key must contain 16-100 letters, digits, underscores or hyphens");
        Long caller = SecurityUtils.getCurrentUserId();
        if (request.getCustomer() == null || !Objects.equals(caller, request.getCustomer().getId()))
            throw new org.springframework.security.access.AccessDeniedException(
                    "Cannot order for another customer");
        String fingerprint;
        try {
            fingerprint =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(json.writeValueAsBytes(request)));
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid order request", e);
        }
        Optional<Long> existing = saga.existing(caller, key, fingerprint);
        if (existing.isPresent()) {
            saga.runForOrder(existing.get());
            return mapper.toResOrderDTO(reader.read(existing.get()));
        }
        OrderCreationContext context =
                OrderCreationContext.builder()
                        .reqOrderDTO(request)
                        .clientIp(ip)
                        .baseUrl(baseUrl)
                        .build();
        validation.handle(
                context); // all quote/identity/network validation precedes the local intent
        // transaction
        Order order =
                Order.builder()
                        .customerId(caller)
                        .restaurantId(request.getRestaurant().getId())
                        .requestKey(key)
                        .requestFingerprint(fingerprint)
                        .orderStatus("PENDING")
                        .paymentStatus("PROCESSING")
                        .paymentMethod(
                                Objects.toString(request.getPaymentMethod(), "")
                                        .toUpperCase(Locale.ROOT))
                        .deliveryAddress(request.getDeliveryAddress())
                        .deliveryLatitude(BigDecimal.valueOf(request.getDeliveryLatitude()))
                        .deliveryLongitude(BigDecimal.valueOf(request.getDeliveryLongitude()))
                        .specialInstructions(request.getSpecialInstructions())
                        .createdAt(Instant.now())
                        .subtotal(context.getSubtotal())
                        .deliveryFee(context.getDeliveryFee())
                        .distanceSnapshot(context.getDistance())
                        .orderItems(context.getOrderItems())
                        .build();
        if (!Set.of("COD", "WALLET", "VNPAY", "SEPAY").contains(order.getPaymentMethod()))
            throw new IdInvalidException("Unsupported payment method");
        Object owner = context.getRestaurantData().get("ownerId");
        if (owner == null)
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Restaurant payment recipient unavailable");
        order.setRestaurantOwnerId(Long.valueOf(owner.toString()));
        order.setCustomerNameSnapshot(
                Objects.toString(context.getCustomerData().get("name"), null));
        order.setCustomerPhoneSnapshot(
                Objects.toString(context.getCustomerData().get("phoneNumber"), null));
        order.setRestaurantNameSnapshot(
                Objects.toString(context.getRestaurantData().get("name"), null));
        List<Long> vouchers =
                request.getVouchers() == null
                        ? List.of()
                        : request.getVouchers().stream().map(ReqOrderDTO.Voucher::getId).toList();
        if (vouchers.size() > 10
                || vouchers.stream().anyMatch(Objects::isNull)
                || new HashSet<>(vouchers).size() != vouchers.size())
            throw new IdInvalidException("Invalid voucher list");
        order.setVoucherIds(vouchers);
        BigDecimal discount = BigDecimal.ZERO;
        if (!vouchers.isEmpty()) {
            discount =
                    payment.calculateVoucherDiscount(
                            new PaymentServiceClient.CalculateDiscountReq(
                                    vouchers,
                                    context.getSubtotal(),
                                    order.getRestaurantId(),
                                    caller,
                                    context.getDeliveryFee()));
            if (discount == null)
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE, "Voucher quote unavailable");
        }
        order.setDiscountAmount(discount);
        order.setTotalAmount(order.getSubtotal().add(order.getDeliveryFee()).subtract(discount));
        if (order.getTotalAmount().signum() <= 0)
            throw new IdInvalidException("Order total must be positive");
        Map<String, BigDecimal> commission =
                payment.calculateCommissions(order.getDeliveryFee(), order.getSubtotal());
        if (commission == null
                || commission.get("driverEarnings") == null
                || commission.get("restaurantEarnings") == null)
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Commission quote unavailable");
        order.setDriverEarningSnapshot(commission.get("driverEarnings"));
        order.setRestaurantEarningSnapshot(commission.get("restaurantEarnings"));
        order.getOrderItems().forEach(item -> item.setOrder(order));
        Long id =
                saga.create(
                        order,
                        ip); // order + durable payment command commit before sending any financial
        // RPC
        saga.runForOrder(id);
        return mapper.toResOrderDTO(reader.read(id));
    }
}
