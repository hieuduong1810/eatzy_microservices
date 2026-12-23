package com.eatzy.auth.service;

import com.eatzy.auth.repository.DriverGeoProjectionRepository;
import com.eatzy.common.outbox.OutboxPublishWindow;
import com.eatzy.common.service.RedisGeoService;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

@Component
public class DriverGeoProjectionWorker {
    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(DriverGeoProjectionWorker.class);
    private final DriverGeoProjectionRepository rows;
    private final RedisGeoService geo;
    private final TransactionTemplate tx;
    private long repairCursor;

    public DriverGeoProjectionWorker(
            DriverGeoProjectionRepository rows,
            RedisGeoService geo,
            PlatformTransactionManager manager) {
        this.rows = rows;
        this.geo = geo;
        this.tx = new TransactionTemplate(manager);
        this.tx.setTimeout(5);
    }

    @Scheduled(fixedDelayString = "${eatzy.driver-geo.delay-ms:1000}")
    public void publishDue() {
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isActualTransactionActive())
            throw new IllegalStateException("GEO worker must run outside a caller transaction");
        var window = OutboxPublishWindow.start();
        for (var row : rows.due(Instant.now(), PageRequest.of(0, 50))) {
            if (window.isExpired()) return;
            var now = Instant.now();
            if (!Integer.valueOf(1)
                    .equals(
                            tx.execute(
                                    s ->
                                            rows.claim(
                                                    row.getUserId(),
                                                    row.getProjectionVersion(),
                                                    now,
                                                    now.plusSeconds(30))))) continue;
            if (window.isExpired()) return;
            try {
                geo.applyDriverProjection(
                        row.getUserId(),
                        row.getProjectionVersion(),
                        row.isOnline(),
                        row.getLatitude(),
                        row.getLongitude(),
                        row.getObservedAt());
                tx.executeWithoutResult(
                        s -> rows.acknowledge(row.getUserId(), row.getProjectionVersion()));
            } catch (RuntimeException failure) {
                // Keep committed SQL intent. Do not log location, payload or credentials.
                tx.executeWithoutResult(
                        s ->
                                rows.retry(
                                        row.getUserId(),
                                        row.getProjectionVersion(),
                                        Instant.now().plusSeconds(5)));
                log.warn("Driver GEO projection deferred after dependency failure");
                return;
            }
        }
    }
    /**
     * Bounded keyset sweep repairs Redis loss; never resets an already-pending failure's backoff.
     */
    @Scheduled(fixedDelayString = "${eatzy.driver-geo.repair-delay-ms:30000}")
    public synchronized void repair() {
        var ids = rows.repairPage(repairCursor, PageRequest.of(0, 100));
        if (ids.isEmpty()) {
            repairCursor = 0;
            return;
        }
        tx.executeWithoutResult(s -> rows.requeue(ids, Instant.now()));
        repairCursor = ids.get(ids.size() - 1);
    }
}
