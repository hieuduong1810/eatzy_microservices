package com.eatzy.auth.repository;

import com.eatzy.auth.domain.OtpDelivery;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

import java.time.Instant;
import java.util.List;

public interface OtpDeliveryRepository extends JpaRepository<OtpDelivery, String> {
    @Query(
            "select d.id from OtpDelivery d where d.status='PENDING' and d.nextAttempt<=:now and"
                    + " d.expiresAt>:now and (d.leaseUntil is null or d.leaseUntil<=:now) order by"
                    + " d.nextAttempt,d.id")
    List<String> due(Instant now, Pageable page);

    @Modifying
    @Query(
            "update OtpDelivery d set d.leaseOwner=:owner,d.leaseUntil=:until,d.version=d.version+1"
                    + " where d.id=:id and d.status='PENDING' and d.nextAttempt<=:now and"
                    + " d.expiresAt>:now and (d.leaseUntil is null or d.leaseUntil<=:now)")
    int claim(String id, String owner, Instant now, Instant until);

    @Query(
            "select d.id from OtpDelivery d where d.status='PENDING' and d.expiresAt<=:now and"
                    + " (d.leaseUntil is null or d.leaseUntil<=:now) order by d.expiresAt,d.id")
    List<String> expired(Instant now, Pageable page);

    @Modifying
    @Query(
            "update OtpDelivery d set"
                + " d.status='EXPIRED',d.encryptedPayload=null,d.leaseOwner=null,d.leaseUntil=null,d.version=d.version+1"
                + " where d.id in :ids and d.status='PENDING' and d.expiresAt<=:now and"
                + " (d.leaseUntil is null or d.leaseUntil<=:now)")
    int expire(List<String> ids, Instant now);

    @Query(
            "select d.id from OtpDelivery d where d.status<>'PENDING' and d.createdAt<:before order"
                    + " by d.createdAt,d.id")
    List<String> terminalBefore(Instant before, Pageable page);
}
