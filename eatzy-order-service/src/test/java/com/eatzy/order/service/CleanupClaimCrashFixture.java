package com.eatzy.order.service;

import java.nio.file.*;
import java.sql.*;
import java.time.Instant;

/** Deliberately killed SQL claim worker. Fixed disposable DB only; does not load application env/config. */
public final class CleanupClaimCrashFixture {
    public static void main(String[] args) throws Exception {
        if (!"true".equals(System.getenv("EATZY_AUDIT_MARIADB")) || args.length != 3)
            throw new IllegalArgumentException("Disposable MariaDB fixture required");
        Path marker = Path.of(args[0]).toAbsolutePath().normalize();
        if (!marker.startsWith(Path.of("build").toAbsolutePath().normalize())
                || !args[1].matches("order:[1-9][0-9]*:cancel")
                || !java.util.Set.of("before-commit", "after-commit").contains(args[2]))
            throw new IllegalArgumentException("Invalid synthetic cleanup fixture identity");
        Class.forName("org.mariadb.jdbc.Driver");
        try (var connection = DriverManager.getConnection("jdbc:mariadb://127.0.0.1:13317/eatzy_audit", "audit", "audit-local-only")) {
            connection.setAutoCommit(false);
            try (var update = connection.prepareStatement("update order_operations set state='PROCESSING',attempts=attempts+1,nextAttemptAt=? where id=? and state='READY'")) {
                update.setTimestamp(1, Timestamp.from(Instant.now().plusSeconds(2)), java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")));
                update.setString(2, args[1]);
                if (update.executeUpdate() != 1) throw new AssertionError("Synthetic cleanup operation was not claimable");
            }
            if (args[2].equals("after-commit")) connection.commit();
            Path pending = marker.resolveSibling(marker.getFileName() + ".pending");
            Files.writeString(pending, args[2]); Files.move(pending, marker, StandardCopyOption.ATOMIC_MOVE);
            while (true) Thread.sleep(1000);
        }
    }
}
