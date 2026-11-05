package com.eatzy.auth.repository;

import com.eatzy.auth.domain.DriverProfile;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Mutations must use committed row state, including when OSIV already loaded the entity. */
@Transactional(propagation = Propagation.MANDATORY)
public class DriverProfileLocksImpl implements DriverProfileLocks {
    @PersistenceContext private EntityManager entityManager;

    @Override
    public Optional<DriverProfile> findLockedByUserId(Long userId) {
        return locked(
                "SELECT dp FROM DriverProfile dp JOIN FETCH dp.user WHERE dp.user.id = :id",
                userId);
    }

    @Override
    public Optional<DriverProfile> findLockedById(Long id) {
        // Use the same owner-based locking query as reservation/online commands, rather than
        // introducing the opposite join lock order for edits addressed by profile ID.
        return entityManager
                .createQuery(
                        "SELECT dp.user.id FROM DriverProfile dp WHERE dp.id = :id", Long.class)
                .setParameter("id", id)
                .getResultList()
                .stream()
                .findFirst()
                .flatMap(this::findLockedByUserId)
                .filter(profile -> profile.getId() == id);
    }

    private Optional<DriverProfile> locked(String query, Long id) {
        Optional<DriverProfile> result = currentRead(query, id);
        if (result.isEmpty()) return result;
        // Hibernate can reuse a cached entity for a locking query. Its refresh after an existing
        // lock emits a non-locking SELECT on MariaDB, which can read the older RR snapshot.
        // Keep the row lock, evict only this entity, then hydrate it with another current read.
        entityManager.detach(result.get());
        // Do not auto-flush the temporarily detached inverse User.driverProfile before relinking
        // it.
        Optional<DriverProfile> fresh =
                entityManager
                        .createQuery(query, DriverProfile.class)
                        .setParameter("id", id)
                        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                        .setFlushMode(jakarta.persistence.FlushModeType.COMMIT)
                        .getResultList()
                        .stream()
                        .findFirst();
        fresh.ifPresent(profile -> profile.getUser().setDriverProfile(profile));
        return fresh;
    }

    private Optional<DriverProfile> currentRead(String query, Long id) {
        return entityManager
                .createQuery(query, DriverProfile.class)
                .setParameter("id", id)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList()
                .stream()
                .findFirst();
    }
}
