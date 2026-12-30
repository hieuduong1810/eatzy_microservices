package com.eatzy.order.controller;

import com.eatzy.common.dto.ResultPaginationDTO;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.order.domain.Order;
import com.eatzy.order.dto.request.ReqDeliveryFeeDTO;
import com.eatzy.order.dto.request.ReqOrderDTO;
import com.eatzy.order.dto.response.ResDeliveryFeeDTO;
import com.eatzy.order.dto.response.ResOrderDTO;
import com.eatzy.order.service.OrderEarningsSummaryService;
import com.eatzy.order.service.OrderService;
import com.turkraft.springfilter.boot.Filter;

import jakarta.validation.Valid;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class OrderController {

    private final OrderService orderService;
    private final OrderEarningsSummaryService earningsSummaryService;

    public OrderController(
            OrderService orderService, OrderEarningsSummaryService earningsSummaryService) {
        this.orderService = orderService;
        this.earningsSummaryService = earningsSummaryService;
    }

    @GetMapping({"/orders/internal/{id}", "/internal/orders/{id}"})
    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('INTERNAL_PAYMENT','INTERNAL_COMMUNICATION','INTERNAL_RESTAURANT','INTERNAL_INTERACTION')")
    public ResponseEntity<ResOrderDTO> getInternalOrder(@PathVariable Long id)
            throws IdInvalidException {
        return ResponseEntity.ok(orderService.getOrderDTOById(id));
    }

    @GetMapping({
        "/orders/internal/driver/{driverId}/active",
        "/internal/orders/driver/{driverId}/active"
    })
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('INTERNAL_COMMUNICATION')")
    public ResponseEntity<ResOrderDTO> getInternalActiveOrder(@PathVariable Long driverId) {
        return ResponseEntity.ok(orderService.getActiveOrderDTOByDriverId(driverId));
    }

    // ==================== CRUD ====================

    @PostMapping("/orders")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<ResOrderDTO> createOrder(
            @Valid @RequestBody ReqOrderDTO reqOrderDTO,
            @RequestHeader("Idempotency-Key") String requestKey,
            jakarta.servlet.http.HttpServletRequest request)
            throws IdInvalidException {

        String clientIp = request.getRemoteAddr();
        String baseUrl =
                request.getScheme()
                        + "://"
                        + request.getServerName()
                        + ":"
                        + request.getServerPort();

        ResOrderDTO orderDTO =
                orderService.createOrderFromReqDTO(reqOrderDTO, clientIp, baseUrl, requestKey);
        return ResponseEntity.status(
                        "ACTIVE".equals(orderDTO.getWorkflowStatus())
                                ? HttpStatus.CREATED
                                : HttpStatus.ACCEPTED)
                .body(orderDTO);
    }

    @GetMapping("/orders/{id}")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.read(#id)")
    public ResponseEntity<ResOrderDTO> getOrderById(@PathVariable("id") Long id)
            throws IdInvalidException {
        ResOrderDTO orderDTO = orderService.getOrderDTOById(id);
        if (orderDTO == null) {
            throw new IdInvalidException("Order not found with id: " + id);
        }
        return ResponseEntity.ok(orderDTO);
    }

    @GetMapping("/orders")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyAuthority('AREA_OVERVIEW', 'AREA_FINANCE')")
    public ResponseEntity<ResultPaginationDTO> getAllOrders(
            @Filter Specification<Order> spec, Pageable pageable) {
        return ResponseEntity.ok(orderService.getAllOrdersDTO(spec, pageable));
    }

    @PutMapping("/orders")
    @org.springframework.security.access.prepost.PreAuthorize("denyAll()")
    public ResponseEntity<ResOrderDTO> updateOrder(@RequestBody Order order)
            throws IdInvalidException {
        return ResponseEntity.ok(orderService.updateOrder(order));
    }

    @DeleteMapping("/orders/{id}")
    @org.springframework.security.access.prepost.PreAuthorize("denyAll()")
    public ResponseEntity<Void> deleteOrder(@PathVariable Long id) {
        orderService.deleteOrder(id);
        return ResponseEntity.noContent().build();
    }

    // ==================== QUERY BY ROLE ====================

    @GetMapping("/orders/restaurant/{restaurantId}")
    @org.springframework.security.access.prepost.PreAuthorize(
            "@orderAccess.restaurant(#restaurantId)")
    public ResponseEntity<ResultPaginationDTO> getOrdersByRestaurant(
            @PathVariable("restaurantId") Long restaurantId,
            @Filter Specification<Order> spec,
            Pageable pageable) {
        return ResponseEntity.ok(
                orderService.getOrdersDTOByRestaurantIdWithSpec(restaurantId, spec, pageable));
    }

    @GetMapping("/orders/customer/{customerId}")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.asCustomer(#customerId)")
    public ResponseEntity<ResultPaginationDTO> getOrdersByCustomer(
            @PathVariable("customerId") Long customerId,
            @Filter Specification<Order> spec,
            Pageable pageable) {
        return ResponseEntity.ok(
                orderService.getOrdersDTOByCustomerIdWithSpec(customerId, spec, pageable));
    }

    @GetMapping("/orders/driver/{driverId}")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.asDriver(#driverId)")
    public ResponseEntity<ResultPaginationDTO> getOrdersByDriver(
            @PathVariable("driverId") Long driverId,
            @Filter Specification<Order> spec,
            Pageable pageable) {
        return ResponseEntity.ok(
                orderService.getOrdersDTOByDriverIdWithSpec(driverId, spec, pageable));
    }

    @GetMapping("/orders/driver/{driverId}/active")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.asDriver(#driverId)")
    public ResponseEntity<ResOrderDTO> getActiveOrderByDriverId(
            @PathVariable("driverId") Long driverId) {
        ResOrderDTO orderDTO = orderService.getActiveOrderDTOByDriverId(driverId);
        if (orderDTO == null) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(orderDTO);
    }

    @GetMapping("/orders/restaurant/{restaurantId}/status/{status}")
    @org.springframework.security.access.prepost.PreAuthorize(
            "@orderAccess.restaurant(#restaurantId)")
    public ResponseEntity<List<ResOrderDTO>> getOrdersByRestaurantAndStatus(
            @PathVariable("restaurantId") Long restaurantId,
            @PathVariable("status") String status) {
        return ResponseEntity.ok(
                orderService.getOrdersDTOByRestaurantIdAndStatus(restaurantId, status));
    }

    @GetMapping("/orders/restaurant/{restaurantId}/date-range")
    @org.springframework.security.access.prepost.PreAuthorize(
            "@orderAccess.restaurant(#restaurantId)")
    public ResponseEntity<List<ResOrderDTO>> getOrdersByRestaurantAndDateRange(
            @PathVariable("restaurantId") Long restaurantId,
            @RequestParam(value = "startDate", required = false) java.time.Instant startDate,
            @RequestParam(value = "endDate", required = false) java.time.Instant endDate) {
        return ResponseEntity.ok(
                orderService.getOrdersDTOByRestaurantIdAndDateRange(
                        restaurantId, startDate, endDate));
    }

    @GetMapping("/orders/restaurant/{restaurantId}/report-page")
    @org.springframework.security.access.prepost.PreAuthorize(
            "@orderAccess.restaurant(#restaurantId)")
    public ResponseEntity<List<ResOrderDTO>> getRestaurantReportPage(
            @PathVariable("restaurantId") Long restaurantId,
            @RequestParam("startDate") java.time.Instant startDate,
            @RequestParam("endDate") java.time.Instant endDate,
            @RequestParam(value = "beforeId", required = false) Long beforeId) {
        return ResponseEntity.ok(
                orderService.getRestaurantReportPage(restaurantId, startDate, endDate, beforeId));
    }

    @GetMapping("/orders/my-restaurant")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RESTAURANT','ADMIN')")
    public ResponseEntity<ResultPaginationDTO> getOrdersByCurrentOwnerRestaurant(
            @Filter Specification<Order> spec, Pageable pageable) throws IdInvalidException {
        return ResponseEntity.ok(orderService.getOrdersByCurrentOwnerRestaurant(spec, pageable));
    }

    @GetMapping("/orders/my-customer")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")
    public ResponseEntity<ResultPaginationDTO> getMyCustomerOrders(
            @Filter Specification<Order> spec, Pageable pageable) throws IdInvalidException {
        Long customerId = SecurityUtils.getCurrentUserId();
        return ResponseEntity.ok(
                orderService.getOrdersDTOByCustomerIdWithSpec(customerId, spec, pageable));
    }

    @GetMapping("/orders/my-driver")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('DRIVER','ADMIN')")
    public ResponseEntity<ResultPaginationDTO> getMyDriverOrders(
            @Filter Specification<Order> spec, Pageable pageable) throws IdInvalidException {
        Long driverId = SecurityUtils.getCurrentUserId();
        return ResponseEntity.ok(
                orderService.getOrdersDTOByDriverIdWithSpec(driverId, spec, pageable));
    }

    @GetMapping("/orders/my-restaurant/status/{status}")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RESTAURANT','ADMIN')")
    public ResponseEntity<List<ResOrderDTO>> getOrdersByCurrentOwnerRestaurantAndStatus(
            @PathVariable("status") String status) throws IdInvalidException {
        return ResponseEntity.ok(orderService.getOrdersByCurrentOwnerRestaurantAndStatus(status));
    }

    // ==================== ORDER LIFECYCLE (State Pattern) ====================

    @PatchMapping("/orders/{id}/restaurant/accept")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.handles(#id)")
    public ResponseEntity<ResOrderDTO> acceptOrderByRestaurant(@PathVariable("id") Long id)
            throws IdInvalidException {
        return ResponseEntity.ok(orderService.acceptOrderByRestaurant(id));
    }

    @PatchMapping("/orders/{id}/restaurant/reject")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.handles(#id)")
    public ResponseEntity<ResOrderDTO> rejectOrderByRestaurant(
            @PathVariable("id") Long id,
            @RequestParam(
                            name = "reason",
                            required = false,
                            defaultValue = "The store declined this order")
                    String reason)
            throws IdInvalidException {
        return ResponseEntity.ok(orderService.rejectOrderByRestaurant(id, reason));
    }

    @PatchMapping("/orders/{id}/customer/cancel")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.customer(#id)")
    public ResponseEntity<ResOrderDTO> cancelOrder(
            @PathVariable("id") Long id,
            @RequestParam(name = "reason", required = false, defaultValue = "This order was cancelled")
                    String reason)
            throws IdInvalidException {
        return ResponseEntity.ok(orderService.cancelOrder(id, reason));
    }

    @PatchMapping("/orders/{id}/restaurant/ready")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.marksReady(#id)")
    public ResponseEntity<ResOrderDTO> markOrderAsReady(@PathVariable("id") Long id)
            throws IdInvalidException {
        return ResponseEntity.ok(orderService.markOrderAsReady(id));
    }

    @PatchMapping("/orders/{id}/assign-driver")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.handles(#id)")
    public ResponseEntity<ResOrderDTO> assignDriver(@PathVariable("id") Long id)
            throws IdInvalidException {
        return ResponseEntity.ok(orderService.assignDriver(id));
    }

    @PatchMapping("/orders/{id}/driver/accept")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.driver(#id)")
    public ResponseEntity<ResOrderDTO> acceptOrderByDriver(@PathVariable("id") Long id)
            throws IdInvalidException {
        return ResponseEntity.ok(
                orderService.acceptOrderByDriver(id, SecurityUtils.getCurrentUserId()));
    }

    @PatchMapping("/orders/{id}/driver/reject")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.driver(#id)")
    public ResponseEntity<ResOrderDTO> rejectOrderByDriver(@PathVariable("id") Long id)
            throws IdInvalidException {
        return ResponseEntity.ok(
                orderService.rejectOrderByDriver(id, SecurityUtils.getCurrentUserId()));
    }

    @PatchMapping("/orders/{id}/driver/picked-up")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.driver(#id)")
    public ResponseEntity<ResOrderDTO> markOrderAsPickedUp(@PathVariable("id") Long id)
            throws IdInvalidException {
        return ResponseEntity.ok(
                orderService.markOrderAsPickedUp(id, SecurityUtils.getCurrentUserId()));
    }

    @PatchMapping("/orders/{id}/driver/arrived")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.driver(#id)")
    public ResponseEntity<ResOrderDTO> markOrderAsArrived(@PathVariable("id") Long id)
            throws IdInvalidException {
        return ResponseEntity.ok(
                orderService.markOrderAsArrived(id, SecurityUtils.getCurrentUserId()));
    }

    @PatchMapping("/orders/{id}/driver/delivered")
    @org.springframework.security.access.prepost.PreAuthorize("@orderAccess.driver(#id)")
    public ResponseEntity<ResOrderDTO> markOrderAsDelivered(@PathVariable("id") Long id)
            throws IdInvalidException {
        ResOrderDTO orderDTO =
                orderService.markOrderAsDelivered(id, SecurityUtils.getCurrentUserId());
        // Settlement and earnings are owned by the durable delivery Saga.
        return ResponseEntity.ok(orderDTO);
    }

    // ==================== DELIVERY FEE (Strategy Pattern) ====================

    @PostMapping("/orders/delivery-fee")
    public ResponseEntity<ResDeliveryFeeDTO> calculateDeliveryFee(
            @Valid @RequestBody ReqDeliveryFeeDTO reqDeliveryFeeDTO) throws IdInvalidException {
        return ResponseEntity.ok(
                orderService.getDeliveryFee(
                        reqDeliveryFeeDTO.getRestaurantId(),
                        BigDecimal.valueOf(reqDeliveryFeeDTO.getDeliveryLatitude()),
                        BigDecimal.valueOf(reqDeliveryFeeDTO.getDeliveryLongitude())));
    }
}
