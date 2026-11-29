package com.eatzy.order.kafka;

import java.nio.file.*;
import java.sql.*;
import java.time.Instant;

/** Deliberately killed child JVM. Fixed disposable audit DB only; never reads application env. */
public final class OutboxClaimCrashFixture {
    public static void main(String[] args) throws Exception {
        if (!"true".equals(System.getenv("EATZY_AUDIT_MARIADB")) || args.length != 3)
            throw new IllegalArgumentException("Isolated MariaDB fixture required");
        Path marker = Path.of(args[0]).toAbsolutePath().normalize();
        if (!marker.startsWith(Path.of("build").toAbsolutePath().normalize()))
            throw new IllegalArgumentException(
                    "Marker must stay in this test module's build directory");
        long id = Long.parseLong(args[1]);
        if (id <= 0 || !java.util.Set.of("before-commit", "after-commit").contains(args[2]))
            throw new IllegalArgumentException("Invalid fixture arguments");
        Class.forName("org.mariadb.jdbc.Driver");
        try (var c =
                DriverManager.getConnection(
                        "jdbc:mariadb://127.0.0.1:13317/eatzy_audit",
                        "audit",
                        "audit-local-only")) {
            c.setAutoCommit(false);
            try (var sql =
                    c.prepareStatement(
                            "update order_outbox set attempts=attempts+1,nextAttemptAt=? where id=?"
                                    + " and published=false and nextAttemptAt<=?")) {
                var utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
                sql.setTimestamp(1, Timestamp.from(Instant.now().plusSeconds(2)), utc);
                sql.setLong(2, id);
                sql.setTimestamp(3, Timestamp.from(Instant.now()), utc);
                if (sql.executeUpdate() != 1)
                    throw new AssertionError("Synthetic row could not be claimed");
            }
            if (args[2].equals("after-commit")) c.commit();
            // Publish the signal only after its contents are complete. Seeing a newly created
            // empty file must not make the parent kill the worker before reading its phase.
            Path pendingMarker = marker.resolveSibling(marker.getFileName() + ".pending");
            Files.writeString(pendingMarker, args[2]);
            Files.move(pendingMarker, marker, StandardCopyOption.ATOMIC_MOVE);
            while (true) Thread.sleep(1000);
        }
    }
}
