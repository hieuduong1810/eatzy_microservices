package com.eatzy.auth.repository;

import com.eatzy.auth.domain.User;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {
    @Query(
            "select new"
                + " com.eatzy.auth.domain.res.auth.AccountState(u.id,u.email,u.name,u.isActive,u.accountBlocked,u.sessionId,r.id,r.name,r.active,u.adminAreas)"
                + " from User u left join u.role r where u.email=:email")
    Optional<com.eatzy.auth.domain.res.auth.AccountState> accountState(
            @Param("email") String email);

    interface OrderDisplay {
        Long getId();

        String getName();

        String getEmail();

        String getPhoneNumber();
    }

    @Query(
            "select u.id as id,u.name as name,u.email as email,u.phoneNumber as phoneNumber from"
                    + " User u where u.id in :ids")
    java.util.List<OrderDisplay> orderDisplay(@Param("ids") java.util.List<Long> ids);

    @Modifying(flushAutomatically = true)
    @Query(
            "update User u set u.refreshToken=null,u.sessionId=null,u.updatedAt=:now where"
                    + " u.role.id=:roleId")
    int revokeSessionsForRole(@Param("roleId") Long roleId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "update User u set u.refreshToken=:token,u.sessionId=:session,u.updatedAt=:now where"
                    + " u.email=:email and u.isActive=true and u.accountBlocked=false")
    int openSession(String email, String token, String session, Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "update User u set u.refreshToken=null,u.sessionId=null,u.updatedAt=:now where"
                    + " u.email=:email and u.sessionId=:session")
    int revokeSession(String email, String session, Instant now);

    @Query(
            "select new com.eatzy.common.dto.UserDisplay(u.id,u.name) from User u where u.id in"
                    + " :ids")
    java.util.List<com.eatzy.common.dto.UserDisplay> findDisplayByIds(java.util.Set<Long> ids);

    User findByEmail(String email);

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.email = :email")
    Optional<User> findLockedByEmail(@Param("email") String email);

    boolean existsByEmail(String email);

    User findByRefreshTokenAndEmail(String refreshToken, String email);

    Optional<User> findByName(String name);

    /** The first one there was: the wallet of the platform belongs to the first administrator. */
    User findFirstByRoleNameOrderByIdAsc(String roleName);

    @Query("select r.name from User u join u.role r where u.id = :id")
    Optional<String> findRoleNameById(@Param("id") Long id);

    @Query("select u from User u join fetch u.role r where upper(r.name) in ('ADMIN','ROLE_ADMIN') order by u.id")
    java.util.List<User> findAdmins();

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.adminAreas = 'ALL' order by u.id")
    java.util.List<User> lockMainAdmins();

    @Modifying(flushAutomatically = true)
    @Query(
            "UPDATE User u SET u.refreshToken = :newToken, u.updatedAt = :updatedAt, u.updatedBy ="
                    + " :email WHERE u.email = :email AND (:newToken IS NULL OR u.isActive = true)")
    int replaceRefreshToken(
            @Param("email") String email,
            @Param("newToken") String newToken,
            @Param("updatedAt") Instant updatedAt);

    @Modifying(flushAutomatically = true)
    @Query(
            "UPDATE User u SET u.refreshToken = :newToken, u.updatedAt = :updatedAt, u.updatedBy ="
                + " u.email WHERE u.id = :userId AND u.refreshToken = :expectedToken AND u.isActive"
                + " = true")
    int rotateRefreshToken(
            @Param("userId") Long userId,
            @Param("expectedToken") String expectedToken,
            @Param("newToken") String newToken,
            @Param("updatedAt") Instant updatedAt);
}
