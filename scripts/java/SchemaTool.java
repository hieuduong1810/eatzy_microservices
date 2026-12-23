import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import java.nio.file.*;
import java.sql.*;
import java.util.*;

import javax.sql.DataSource;

/** Offline DDL generation and destructive verification restricted to a disposable local fixture. */
public final class SchemaTool {
    public static void main(String[] args) throws Exception {
        String mode = args[0], service = args[1];
        String domain = service.replace("eatzy-", "").replace("-service", "").replace("-", "");
        String entities = "com.eatzy." + domain + ".domain";
        if ("generate".equals(mode)) {
            Path output = Path.of(args[2]);
            Files.createDirectories(output.getParent());
            Files.deleteIfExists(output);
            var options = new HashMap<String, Object>();
            options.put("hibernate.dialect", "org.hibernate.dialect.MariaDBDialect");
            options.put("hibernate.boot.allow_jdbc_metadata_access", false);
            options.put("jakarta.persistence.schema-generation.database.action", "none");
            options.put("jakarta.persistence.schema-generation.scripts.action", "create");
            options.put(
                    "jakarta.persistence.schema-generation.scripts.create-target",
                    output.toString());
            open(entities, null, options).destroy();
            System.out.println("Generated review-only DDL: " + output);
            return;
        }
        if (!"verify".equals(mode) || !"true".equals(System.getenv("EATZY_AUDIT_SCHEMA")))
            throw new IllegalArgumentException(
                    "Use generate, or verify with the isolated schema fixture");
        // Credentials/port belong only to scripts/verify-schema-migrations.ps1. No configurable
        // production URL.
        String database = "audit_" + domain;
        var root =
                new DriverManagerDataSource(
                        "jdbc:mariadb://127.0.0.1:13318/", "root", "audit-schema-root-only");
        try (var connection = root.getConnection();
                var sql = connection.createStatement()) {
            sql.execute("create database " + database);
            sql.execute("create database " + database + "_legacy");
        }
        var data =
                new DriverManagerDataSource(
                        "jdbc:mariadb://127.0.0.1:13318/" + database,
                        "root",
                        "audit-schema-root-only");
        var flyway = migration(data);
        int applied = flyway.migrate().migrationsExecuted;
        if (applied < 1 || flyway.migrate().migrationsExecuted != 0)
            throw new AssertionError("Fresh migration/replay did not behave as expected");
        flyway.validate();
        open(entities, data, Map.of("hibernate.hbm2ddl.auto", "validate")).destroy();
        if ("restaurant".equals(domain)) verifyRestaurantTypeUpgrade(root);
        if ("auth".equals(domain)) {
            verifyDriverKycUpgrade(root);
            verifyRbacUpgrade(root);
        }

        // A pre-existing unversioned DB must never be adopted automatically.
        var legacy =
                new DriverManagerDataSource(
                        "jdbc:mariadb://127.0.0.1:13318/" + database + "_legacy",
                        "root",
                        "audit-schema-root-only");
        try (var c = legacy.getConnection();
                var sql = c.createStatement()) {
            sql.execute("create table owner_data (id bigint primary key, value_text varchar(50))");
            sql.execute("insert into owner_data values (1, 'must survive')");
        }
        try {
            migration(legacy).migrate();
            throw new AssertionError("Unversioned legacy database was silently adopted");
        } catch (FlywayException expected) {
            try (var c = legacy.getConnection();
                    var sql = c.createStatement();
                    var rows = sql.executeQuery("select value_text from owner_data where id=1")) {
                if (!rows.next() || !"must survive".equals(rows.getString(1)))
                    throw new AssertionError("Legacy data changed");
            }
        }
        // Checksum corruption must fail validation; only this synthetic fixture is changed.
        int originalChecksum;
        try (var c = data.getConnection();
                var sql = c.createStatement();
                var row =
                        sql.executeQuery(
                                "select checksum from flyway_schema_history where version='1'")) {
            if (!row.next()) throw new AssertionError("Missing V1 history");
            originalChecksum = row.getInt(1);
        }
        try (var c = data.getConnection();
                var sql = c.createStatement()) {
            sql.executeUpdate("update flyway_schema_history set checksum=123 where version='1'");
        }
        try {
            flyway.validate();
            throw new AssertionError("Corrupted migration checksum was accepted");
        } catch (FlywayException expected) {
            /* expected, clean/repair are never enabled in the app */
        }
        try (var c = data.getConnection();
                var sql = c.createStatement()) {
            sql.executeUpdate(
                    "update flyway_schema_history set checksum="
                            + originalChecksum
                            + " where version='1'");
            sql.execute(
                    "create table audit_restore_canary (id bigint primary key, value_text"
                            + " varchar(50))");
            sql.execute("insert into audit_restore_canary values (1, 'synthetic-backup-proof')");
        }
        flyway.validate();
        System.out.println(
                "SCHEMA_VERIFIED "
                        + service
                        + " fresh/replay/entity-validation/legacy-refusal/checksum");
    }

    private static Flyway migration(DataSource data) {
        return Flyway.configure()
                .dataSource(data)
                .locations("classpath:db/migration")
                .baselineOnMigrate(false)
                .cleanDisabled(true)
                .validateOnMigrate(true)
                .load();
    }

    /** V3 approved/live profile data must survive the additive V4 migration unchanged. */
    private static void verifyDriverKycUpgrade(DataSource root) throws Exception {
        String database = "audit_auth_kyc_upgrade";
        try (var c = root.getConnection();
                var sql = c.createStatement()) {
            sql.execute("create database " + database);
        }
        var data =
                new DriverManagerDataSource(
                        "jdbc:mariadb://127.0.0.1:13318/" + database,
                        "root",
                        "audit-schema-root-only");
        Flyway.configure()
                .dataSource(data)
                .locations("classpath:db/migration")
                .target("3")
                .baselineOnMigrate(false)
                .cleanDisabled(true)
                .load()
                .migrate();
        try (var c = data.getConnection();
                var sql = c.createStatement()) {
            sql.execute(
                    "insert into"
                        + " driver_profiles(id,national_id_number,national_id_status,vehicle_details,status,reserved_order_id,cod_limit,completed_trips)"
                        + " values (17,'SYNTHETIC-ID',1,'Synthetic"
                        + " vehicle','UNAVAILABLE',71,123.45,9)");
        }
        if (Flyway.configure()
                        .dataSource(data)
                        .locations("classpath:db/migration")
                        .target("4")
                        .baselineOnMigrate(false)
                        .cleanDisabled(true)
                        .load()
                        .migrate()
                        .migrationsExecuted
                != 1) throw new AssertionError("V3 to V4 must apply exactly one migration");
        try (var c = data.getConnection();
                var sql = c.createStatement();
                var r =
                        sql.executeQuery(
                                "select"
                                    + " national_id_number,national_id_status,vehicle_details,status,reserved_order_id,cod_limit,completed_trips,active_kyc_revision_id,pending_kyc_revision_id,next_kyc_revision_number"
                                    + " from driver_profiles where id=17")) {
            if (!r.next()
                    || !"SYNTHETIC-ID".equals(r.getString(1))
                    || r.getInt(2) != 1
                    || !"Synthetic vehicle".equals(r.getString(3))
                    || !"UNAVAILABLE".equals(r.getString(4))
                    || r.getLong(5) != 71
                    || r.getBigDecimal(6).compareTo(new java.math.BigDecimal("123.45")) != 0
                    || r.getInt(7) != 9
                    || r.getObject(8) != null
                    || r.getObject(9) != null
                    || r.getLong(10) != 0)
                throw new AssertionError("V4 changed the approved/live profile");
        }
        try (var c = data.getConnection();
                var sql = c.createStatement();
                var r = sql.executeQuery("select count(*) from driver_kyc_revisions")) {
            if (!r.next() || r.getLong(1) != 0)
                throw new AssertionError("Migration fabricated legacy review history");
        }
        if (Flyway.configure()
                        .dataSource(data)
                        .locations("classpath:db/migration")
                        .target("5")
                        .baselineOnMigrate(false)
                        .cleanDisabled(true)
                        .load()
                        .migrate()
                        .migrationsExecuted
                != 1) throw new AssertionError("V4 to V5 must apply exactly one migration");
        try (var c = data.getConnection();
                var sql = c.createStatement();
                var r =
                        sql.executeQuery(
                                "select geo_projection_sequence from driver_profiles where"
                                        + " id=17")) {
            if (!r.next() || r.getLong(1) != 0)
                throw new AssertionError(
                        "V5 must initialize the projection sequence without changing the profile");
        }
        System.out.println("DRIVER_GEO_UPGRADE_VERIFIED V4-to-V5 additive projection metadata");
        System.out.println(
                "DRIVER_KYC_UPGRADE_VERIFIED V3-to-V4 preserves"
                        + " identity/approval/reservation/COD/trips; no invented history");
    }

    /** Each unique-index upgrade refuses duplicates without rewriting identities or links. */
    private static void verifyRbacUpgrade(DataSource root) throws Exception {
        for (String kind : List.of("permission", "role")) {
            String database = "audit_auth_rbac_" + kind;
            try (var c = root.getConnection();
                    var sql = c.createStatement()) {
                sql.execute("create database " + database);
            }
            var data =
                    new DriverManagerDataSource(
                            "jdbc:mariadb://127.0.0.1:13318/" + database,
                            "root",
                            "audit-schema-root-only");
            Flyway.configure()
                    .dataSource(data)
                    .locations("classpath:db/migration")
                    .target("5")
                    .baselineOnMigrate(false)
                    .cleanDisabled(true)
                    .load()
                    .migrate();
            try (var c = data.getConnection();
                    var sql = c.createStatement()) {
                sql.execute(
                        "insert into roles(id,name,active) values (1,'Shared',1),(2,'"
                                + (kind.equals("role") ? "Shared" : "Second")
                                + "',1)");
                sql.execute(
                        "insert into permissions(id,name,api_path,method,module) values"
                                + " (1,'First','/synthetic','GET','SYNTHETIC'),(2,'Second','"
                                + (kind.equals("permission") ? "/synthetic" : "/second")
                                + "','GET','SYNTHETIC')");
                sql.execute(
                        "insert into permission_role(permission_id,role_id) values (1,1),(2,2)");
                sql.execute(
                        "insert into users(id,email,password,account_blocked,role_id) values"
                            + " (1,'first@example.test','synthetic',0,1),(2,'second@example.test','synthetic',0,2)");
            }
            var upgrade = migration(data);
            try {
                upgrade.migrate();
                throw new AssertionError("Duplicate " + kind + " was accepted");
            } catch (FlywayException expected) {
                assertRbacIdentities(data);
            }
            // Explicit fixture reconciliation; never merge real grants/users automatically.
            try (var c = data.getConnection();
                    var sql = c.createStatement()) {
                sql.execute(
                        kind.equals("permission")
                                ? "update permissions set api_path='/reconciled' where id=2"
                                : "update roles set name='Reconciled' where id=2");
            }
            upgrade.repair();
            int pending = upgrade.info().pending().length;
            int applied = upgrade.migrate().migrationsExecuted;
            if (pending < (kind.equals("permission") ? 2 : 1)
                    || applied != pending
                    || upgrade.migrate().migrationsExecuted != 0)
                throw new AssertionError("RBAC upgrade/replay mismatch");
            upgrade.validate();
            assertRbacIdentities(data);
            try (var c = data.getConnection();
                    var sql = c.createStatement()) {
                for (String insert :
                        List.of(
                                "insert into roles(name,active) values ('Shared',1)",
                                "insert into permissions(name,api_path,method,module) values"
                                        + " ('Blocked','/synthetic','GET','SYNTHETIC')")) {
                    try {
                        sql.execute(insert);
                        throw new AssertionError("RBAC unique constraint missing");
                    } catch (SQLException expected) {
                        if (expected.getSQLState() == null
                                || !expected.getSQLState().startsWith("23")) throw expected;
                    }
                }
            }
            assertRbacIdentities(data);
        }
        System.out.println(
                "RBAC_UPGRADE_VERIFIED V5-to-V6/V7"
                        + " duplicate-refusal/identities-links-preserved/reconciled-replay/unique");
    }

    private static void assertRbacIdentities(DataSource data) throws Exception {
        try (var c = data.getConnection();
                var sql = c.createStatement()) {
            for (String query :
                    List.of(
                            "select count(*) from roles where id in (1,2)",
                            "select count(*) from permissions where id in (1,2)",
                            "select count(*) from permission_role where (permission_id=1 and"
                                    + " role_id=1) or (permission_id=2 and role_id=2)",
                            "select count(*) from users where (id=1 and role_id=1) or (id=2 and"
                                    + " role_id=2)")) {
                try (var rows = sql.executeQuery(query)) {
                    if (!rows.next() || rows.getInt(1) != 2)
                        throw new AssertionError("RBAC migration rewrote identities/links");
                }
            }
        }
    }

    /** V1 data, a refused V2, then an explicitly reconciled retry in a disposable DB only. */
    private static void verifyRestaurantTypeUpgrade(DataSource root) throws Exception {
        String database = "audit_restaurant_type_upgrade";
        try (var c = root.getConnection();
                var sql = c.createStatement()) {
            sql.execute("create database " + database);
        }
        var data =
                new DriverManagerDataSource(
                        "jdbc:mariadb://127.0.0.1:13318/" + database,
                        "root",
                        "audit-schema-root-only");
        Flyway.configure()
                .dataSource(data)
                .locations("classpath:db/migration")
                .target("1")
                .baselineOnMigrate(false)
                .cleanDisabled(true)
                .load()
                .migrate();
        try (var c = data.getConnection();
                var sql = c.createStatement()) {
            sql.execute(
                    "insert into restaurant_types(id,name,slug,display_order) values"
                            + " (1,'First','duplicate',7),(2,'Second','duplicate',9)");
        }
        try (var c = data.getConnection();
                var sql = c.createStatement()) {
            sql.execute(
                    "insert into restaurants(id,name,slug) values"
                            + " (100,'Synthetic','type-upgrade')");
            sql.execute("insert into restaurant_restaurant_type values (100,1),(100,2)");
        }
        var upgrade = migration(data);
        try {
            upgrade.migrate();
            throw new AssertionError("Duplicate restaurant type slugs were accepted by V2");
        } catch (FlywayException expected) {
            try (var c = data.getConnection();
                    var sql = c.createStatement();
                    var rows =
                            sql.executeQuery(
                                    "select count(*) from restaurant_types where"
                                            + " slug='duplicate'")) {
                if (!rows.next() || rows.getInt(1) != 2)
                    throw new AssertionError("Failed V2 changed existing duplicate rows");
            }
        }
        // Explicit repair of synthetic data/history only; never an app startup policy.
        try (var c = data.getConnection();
                var sql = c.createStatement()) {
            sql.execute("update restaurant_types set slug='reconciled' where id=2");
        }
        upgrade.repair();
        int pending = upgrade.info().pending().length;
        if (pending < 1 || upgrade.migrate().migrationsExecuted != pending
                || upgrade.migrate().migrationsExecuted != 0)
            throw new AssertionError("Reconciled restaurant type upgrade/replay failed");
        upgrade.validate();
        try (var c = data.getConnection();
                var sql = c.createStatement()) {
            try {
                sql.execute(
                        "insert into restaurant_types(name,slug,display_order) values"
                                + " ('Blocked','duplicate',0)");
                throw new AssertionError("Migrated restaurant type unique constraint is missing");
            } catch (SQLException expected) {
                if (expected.getSQLState() == null || !expected.getSQLState().startsWith("23"))
                    throw expected;
            }
            try (var rows = sql.executeQuery("select count(*) from restaurant_types")) {
                if (!rows.next() || rows.getInt(1) != 2)
                    throw new AssertionError("Restaurant type rows changed after rejected insert");
            }
            try (var rows =
                    sql.executeQuery(
                            "select count(*) from restaurant_restaurant_type where"
                                    + " restaurant_id=100 and restaurant_type_id in (1,2)")) {
                if (!rows.next() || rows.getInt(1) != 2)
                    throw new AssertionError("Restaurant/type associations changed during upgrade");
            }
        }
        System.out.println(
                "RESTAURANT_TYPE_UPGRADE_VERIFIED"
                        + " duplicate-refusal/data-preserved/reconciled-replay/unique");
    }

    private static LocalContainerEntityManagerFactoryBean open(
            String entities, DataSource data, Map<String, Object> options) {
        var factory = new LocalContainerEntityManagerFactoryBean();
        if (data != null) factory.setDataSource(data);
        factory.setPackagesToScan(entities);
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        var settings = new HashMap<String, Object>(options);
        settings.put(
                "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl");
        settings.put(
                "hibernate.implicit_naming_strategy",
                "org.springframework.boot.hibernate.SpringImplicitNamingStrategy");
        factory.setJpaPropertyMap(settings);
        factory.afterPropertiesSet();
        return factory;
    }
}
