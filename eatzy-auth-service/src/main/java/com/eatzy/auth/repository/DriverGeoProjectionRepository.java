package com.eatzy.auth.repository;

import com.eatzy.auth.domain.DriverGeoProjection;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

public interface DriverGeoProjectionRepository extends JpaRepository<DriverGeoProjection, Long> {
    long countByPublishedFalse();

    @Modifying(flushAutomatically = true)
    @Query(
            value =
                    """
        INSERT INTO driver_geo_projections
          (user_id,projection_version,online,latitude,longitude,observed_at,published,next_attempt_at)
        VALUES (:id,:version,:online,:lat,:lng,:observed,false,:now)
        ON DUPLICATE KEY UPDATE
          observed_at=CASE WHEN :seed=false AND :online=true AND online=true AND published=false
            AND latitude=:lat AND longitude=:lng THEN observed_at ELSE :observed END,
          projection_version=:version,online=:online,latitude=:lat,longitude=:lng,
          published=false,next_attempt_at=:now
        """,
            nativeQuery = true)
    void stage(
            @Param("id") Long id,
            @Param("version") String version,
            @Param("online") boolean online,
            @Param("lat") java.math.BigDecimal latitude,
            @Param("lng") java.math.BigDecimal longitude,
            @Param("observed") Instant observed,
            @Param("seed") boolean seed,
            @Param("now") Instant now);

    @Transactional(readOnly = true)
    @QueryHints(
            @jakarta.persistence.QueryHint(
                    name = "jakarta.persistence.query.timeout",
                    value = "5000"))
    @Query(
            "select p from DriverGeoProjection p where p.published=false and p.nextAttemptAt<=:now"
                    + " order by p.nextAttemptAt,p.userId")
    List<DriverGeoProjection> due(@Param("now") Instant now, Pageable page);

    @Modifying
    @Query(
            "update DriverGeoProjection p set p.nextAttemptAt=:until where p.userId=:id and"
                + " p.projectionVersion=:version and p.published=false and p.nextAttemptAt<=:now")
    int claim(
            @Param("id") Long id,
            @Param("version") String version,
            @Param("now") Instant now,
            @Param("until") Instant until);

    @Modifying
    @Query(
            "update DriverGeoProjection p set p.published=true where p.userId=:id and"
                    + " p.projectionVersion=:version and p.published=false")
    int acknowledge(@Param("id") Long id, @Param("version") String version);

    @Modifying
    @Query(
            "update DriverGeoProjection p set p.nextAttemptAt=:due where p.userId=:id and"
                    + " p.projectionVersion=:version and p.published=false")
    int retry(@Param("id") Long id, @Param("version") String version, @Param("due") Instant due);

    @Transactional(readOnly = true)
    @Query("select p.userId from DriverGeoProjection p where p.userId>:after order by p.userId")
    List<Long> repairPage(@Param("after") Long after, Pageable page);

    @Modifying
    @Query(
            "update DriverGeoProjection p set p.published=false,p.nextAttemptAt=:now where p.userId"
                    + " in :ids and p.published=true")
    int requeue(@Param("ids") List<Long> ids, @Param("now") Instant now);
}
