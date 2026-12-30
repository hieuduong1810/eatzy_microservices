package com.eatzy.communication.push;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Pushes are an extra: whatever goes wrong with them, the inbox and the live connection go on. */
@Slf4j
@Service
public class PushService {
    private static final int BATCH = 50;
    private static final int MAX_ATTEMPTS = 6;
    private static final Duration LEASE = Duration.ofSeconds(60);
    private final PushQueue queue;
    private final FcmClient fcm;
    private final ExecutorService senders = Executors.newFixedThreadPool(8, task -> {
        Thread thread = new Thread(task, "push-sender");
        thread.setDaemon(true);
        return thread;
    });

    public PushService(PushQueue queue, FcmClient fcm) {
        this.queue = queue;
        this.fcm = fcm;
    }

    public void tell(Long userId, String deliveryKey, PushNews news) {
        if (userId == null || news == null || !fcm.isConfigured()) return;
        try {
            queue.add(userId, deliveryKey, news);
        } catch (RuntimeException failure) {
            log.warn("Push was not queued: {}", failure.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "${app.push.delay-ms:1000}")
    public void send() {
        if (!fcm.isConfigured()) return;
        try {
            List<Callable<Void>> work = queue.claim(BATCH, LEASE).stream()
                    .<Callable<Void>>map(due -> () -> { send(due); return null; }).toList();
            if (!work.isEmpty()) senders.invokeAll(work);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException failure) {
            log.warn("Pushes deferred: {}", failure.getClass().getSimpleName());
        }
    }

    private void send(PushQueue.Due due) {
        try {
            switch (fcm.send(due)) {
                case SENT, REFUSED -> queue.sent(due.id());
                case GONE -> queue.removeDevice(due.deviceId());
                case LATER -> {
                    if (due.attempts() + 1 >= MAX_ATTEMPTS) queue.sent(due.id());
                    else queue.retryAfter(due.id(), Duration.ofSeconds(2L << due.attempts()));
                }
            }
        } catch (RuntimeException failure) {
            // The lease runs out, and it is tried again
            log.warn("Push deferred: {}", failure.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "${app.push.cleanup-delay-ms:3600000}")
    public void cleanup() {
        try { queue.cleanup(); }
        catch (RuntimeException failure) { log.warn("Push cleanup deferred: {}", failure.getClass().getSimpleName()); }
    }

    @PreDestroy
    void stop() { senders.shutdownNow(); }
}
