package com.eatzy.order.repository;

import com.eatzy.order.domain.Order;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface OrderRepository
        extends JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {
    interface LocationRecipient {
        Long getId();

        Long getCustomerId();
    }

    @Query(
            "select o.id as id,o.customerId as customerId from Order o where o.id=:id and"
                + " o.driverId=:driverId and o.assignedAt is null and (o.workflowStatus='ACTIVE' or"
                + " o.workflowStatus is null) and o.orderStatus in"
                + " ('DRIVER_ASSIGNED','READY','PICKED_UP','ARRIVED')")
    java.util.Optional<LocationRecipient> locationRecipient(
            @Param("id") Long id, @Param("driverId") Long driverId);

    interface AccessScope {
        Long getCustomerId();

        Long getDriverId();

        Long getRestaurantId();
    }

    @Query(
            "select o.customerId as customerId,o.driverId as driverId,o.restaurantId as"
                + " restaurantId from Order o where o.id=:id")
    java.util.Optional<AccessScope> accessScope(@Param("id") Long id);

    interface ReadBounds {
        long getItemCount();

        long getOptionCount();

        long getVoucherCount();
    }

    @Query(
            value =
                    """
        select (select count(*) from (select i.id from order_items i where i.order_id in :ids limit 1001) bounded_items) as itemCount,
        (select count(*) from (select p.id from order_item_options p join order_items i on i.id=p.order_item_id where i.order_id in :ids limit 5001) bounded_options) as optionCount,
        (select count(*) from (select v.order_id from voucher_order v where v.order_id in :ids limit 1001) bounded_vouchers) as voucherCount
        """,
            nativeQuery = true)
    ReadBounds readBounds(@Param("ids") List<Long> ids);

    interface DeliveredCount {
        Long getRestaurantId();

        Long getOrders();
    }

    @Query("select o.restaurantId as restaurantId, count(o) as orders from Order o where o.orderStatus='DELIVERED' and o.restaurantId is not null group by o.restaurantId")
    List<DeliveredCount> deliveredCounts();

    long countByWorkflowStatus(String workflowStatus);

    java.util.Optional<Order> findByCustomerIdAndRequestKey(Long customerId, String requestKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    java.util.Optional<Order> findForUpdate(@Param("id") Long id);

    List<Order> findByCustomerId(Long customerId);

    List<Order> findByRestaurantId(Long restaurantId);

    List<Order> findByDriverId(Long driverId);

    List<Order> findByOrderStatus(String orderStatus);

    List<Order> findByCustomerIdAndOrderStatus(Long customerId, String orderStatus);

    List<Order> findByRestaurantIdAndOrderStatus(Long restaurantId, String orderStatus);

    List<Order> findByDriverIdAndOrderStatus(Long driverId, String orderStatus);

    List<Order> findByRestaurantIdOrderByCreatedAtDesc(Long restaurantId);

    List<Order> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

    List<Order> findByDriverIdOrderByCreatedAtDesc(Long driverId);

    List<Order> findByPaymentMethodAndPaymentStatusAndCreatedAtBefore(
            String paymentMethod, String paymentStatus, Instant createdAt);

    List<Order> findByOrderStatusAndCreatedAtBefore(String orderStatus, Instant createdAt);

    List<Order> findByOrderStatusAndPreparingAtBefore(String orderStatus, Instant preparingAt);

    List<Order> findByOrderStatusAndDriverIdIsNullOrderByPreparingAtAsc(String orderStatus);

    List<Order> findByOrderStatusAndDriverIdIsNullOrderByPreparingAtAsc(
            String orderStatus, org.springframework.data.domain.Pageable pageable);

    List<Order> findByOrderStatusInAndDriverIdIsNullOrderByPreparingAtAsc(
            List<String> orderStatus, org.springframework.data.domain.Pageable pageable);

    List<Order> findByPaymentMethodAndPaymentStatusAndCreatedAtBefore(
            String paymentMethod,
            String paymentStatus,
            Instant createdAt,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.QueryHints(@jakarta.persistence.QueryHint(name = "jakarta.persistence.query.timeout", value = "5000"))
    List<Order> findByPaymentMethodAndPaymentStatusAndRequestKeyIsNotNullAndCreatedAtBefore(
            String method, String paymentStatus, Instant cutoff, org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.QueryHints(@jakarta.persistence.QueryHint(name = "jakarta.persistence.query.timeout", value = "5000"))
    List<Order> findByOrderStatusAndRequestKeyIsNotNullAndCreatedAtBefore(
            String status, Instant cutoff, org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.QueryHints(@jakarta.persistence.QueryHint(name = "jakarta.persistence.query.timeout", value = "5000"))
    List<Order> findByOrderStatusInAndDriverIdIsNullAndRequestKeyIsNotNullAndPreparingAtBefore(
            List<String> states, Instant cutoff, org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.QueryHints(@jakarta.persistence.QueryHint(name = "jakarta.persistence.query.timeout", value = "5000"))
    List<Order> findByOrderStatusInAndDriverIdIsNotNullAndRequestKeyIsNotNullAndAssignedAtBefore(
            List<String> states, Instant cutoff, org.springframework.data.domain.Pageable pageable);

    List<Order> findByOrderStatusAndCreatedAtBefore(
            String orderStatus,
            Instant createdAt,
            org.springframework.data.domain.Pageable pageable);

    List<Order> findByOrderStatusAndPreparingAtBefore(
            String orderStatus,
            Instant preparingAt,
            org.springframework.data.domain.Pageable pageable);

    List<Order> findByOrderStatusInAndDriverIdIsNotNullAndAssignedAtBefore(
            List<String> orderStatus,
            Instant assignedAt,
            org.springframework.data.domain.Pageable pageable);

    long countByOrderStatusInAndDriverIdIsNull(List<String> statuses);

    List<Order> findByOrderStatusAndDriverIdIsNotNullAndAssignedAtBefore(
            String orderStatus, Instant assignedAt);

    List<Order> findByRestaurantIdAndCreatedAtBetweenOrderByCreatedAtDesc(
            Long restaurantId, Instant startDate, Instant endDate);

    List<Order> findByRestaurantIdAndCreatedAtBetweenOrderByCreatedAtDesc(
            Long restaurantId,
            Instant startDate,
            Instant endDate,
            org.springframework.data.domain.Pageable pageable);

    List<Order> findByRestaurantIdAndCreatedAtBetweenAndIdLessThanOrderByIdDesc(
            Long restaurantId,
            Instant startDate,
            Instant endDate,
            Long beforeId,
            org.springframework.data.domain.Pageable pageable);

    Long countByRestaurantIdAndOrderStatusAndCreatedAtBetween(
            Long restaurantId, String status, Instant startDate, Instant endDate);

    Order findFirstByDriverIdAndOrderStatusIn(Long driverId, List<String> statuses);
}
