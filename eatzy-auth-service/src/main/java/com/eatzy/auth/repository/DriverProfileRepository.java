package com.eatzy.auth.repository;

import com.eatzy.auth.domain.DriverProfile;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public interface DriverProfileRepository
        extends JpaRepository<DriverProfile, Long>,
                JpaSpecificationExecutor<DriverProfile>,
                DriverProfileLocks {
    interface OrderDisplay {
        Long getUserId();

        String getAvatar();

        String getVehicleType();

        String getVehicleDetails();

        BigDecimal getAverageRating();

        Integer getCompletedTrips();

        String getVehicleLicensePlate();

        Long getReservedOrderId();

        Boolean getUserActive();

        Boolean getRoleActive();

        String getRoleName();

        String getStatus();
    }

    @Query(
            "select p.user.id as userId,p.profilePhoto as avatar,p.vehicleType as"
                + " vehicleType,p.vehicleDetails as vehicleDetails,p.averageRating as"
                + " averageRating,p.completedTrips as completedTrips,p.vehicleLicensePlate as"
                + " vehicleLicensePlate,p.reservedOrderId as reservedOrderId,p.user.isActive as"
                + " userActive,p.user.role.active as roleActive,p.user.role.name as"
                + " roleName,p.status as status from DriverProfile p where p.user.id in :ids")
    List<OrderDisplay> orderDisplay(@Param("ids") List<Long> ids);

    Optional<DriverProfile> findByUserId(Long userId);

    @Query("SELECT dp.user.id FROM DriverProfile dp WHERE dp.id = :id")
    Optional<Long> findOwnerIdById(@Param("id") Long id);

    boolean existsByUserId(Long userId);

    long countByStatus(String status);

    @Query(
            "SELECT dp FROM DriverProfile dp WHERE dp.user.id IN :userIds AND dp.status ="
                + " 'AVAILABLE'")
    List<DriverProfile> findByUserIds(@Param("userIds") List<Long> userIds);

    @Query(
            "SELECT dp FROM DriverProfile dp WHERE dp.user.id IN :userIds AND dp.status ="
                + " 'AVAILABLE' AND dp.codLimit >= :minCodLimit")
    List<DriverProfile> findByUserIdsWithCodLimit(
            @Param("userIds") List<Long> userIds, @Param("minCodLimit") BigDecimal minCodLimit);
}
