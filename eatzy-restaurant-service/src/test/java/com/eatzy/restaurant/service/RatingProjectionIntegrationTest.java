package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import com.eatzy.common.event.ReviewRatingChange;
import com.eatzy.common.event.ReviewRatingProjection;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class RatingProjectionIntegrationTest {
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    ReviewRatingProjection projection;
    @BeforeEach void setup() {
        DataSource ds = "true".equals(System.getenv("EATZY_AUDIT_MARIADB"))
                ? new DriverManagerDataSource("jdbc:mariadb://127.0.0.1:13317/eatzy_audit", "audit", "audit-local-only")
                : new DriverManagerDataSource("jdbc:h2:mem:rating;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000", "sa", "");
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        projection = new ReviewRatingProjection(jdbc);
        jdbc.execute("drop table if exists review_rating_projection");
        jdbc.execute("drop table if exists restaurants");
        jdbc.execute("drop table if exists driver_profiles");
        jdbc.execute("create table restaurants (id bigint primary key, name varchar(255),average_rating decimal(3,2),one_star_count int,two_star_count int,three_star_count int,four_star_count int,five_star_count int)");
        jdbc.execute("create table driver_profiles (id bigint primary key,user_id bigint unique,average_rating decimal(3,2))");
        jdbc.execute("create table review_rating_projection (review_id bigint primary key,target_id bigint not null,revision bigint not null,rating int)");
        jdbc.execute("create index idx_rating_target on review_rating_projection(target_id,rating)");
        jdbc.update("insert into restaurants(id,name,average_rating) values(10,'Same name',0),(11,'Same name',0)");
        jdbc.update("insert into driver_profiles(id,user_id,average_rating) values(90,20,0)");
    }
    void apply(long review, long revision, Integer rating) {
        tx.executeWithoutResult(status -> projection.apply(new ReviewRatingChange(review,"restaurant",10,revision,rating,rating==null)));
    }
    BigDecimal average() { return jdbc.queryForObject("select average_rating from restaurants where id=10",BigDecimal.class); }
    @Test void createEditDeleteReplayAndRenamesRemainConsistent() {
        apply(1,0,5); apply(2,0,3);
        assertThat(average()).isEqualByComparingTo("4");
        jdbc.update("update restaurants set name='Renamed' where id=10");
        apply(1,1,1); apply(1,0,5); apply(2,0,3);
        assertThat(average()).isEqualByComparingTo("2");
        assertThat(jdbc.queryForObject("select one_star_count from restaurants where id=10",Integer.class)).isOne();
        apply(1,2,null); apply(1,1,1);
        assertThat(average()).isEqualByComparingTo("3");
        apply(2,1,null); apply(2,0,3);
        assertThat(average()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select average_rating from restaurants where id=11",BigDecimal.class)).isEqualByComparingTo("0");
    }
    @Test void deletionBeforeCreateLeavesATombstone() {
        apply(1,3,null); apply(1,0,5); apply(1,2,4);
        assertThat(average()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select count(*) from review_rating_projection",Integer.class)).isOne();
    }
    @Test void failedProjectionRollsBackReceiptAndCanReplay() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            projection.apply(new ReviewRatingChange(1,"restaurant",10,0,5,false));
            throw new IllegalStateException("lost transaction");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(average()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select count(*) from review_rating_projection",Integer.class)).isZero();
        apply(1,0,5); assertThat(average()).isEqualByComparingTo("5");
    }
    @Test void twoWorkersSerializeOneTargetAndReplayWithoutLostRatings() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            var gate = new CountDownLatch(1);
            var a = executor.submit(() -> { gate.await(); apply(1,0,5); return null; });
            var b = executor.submit(() -> { gate.await(); apply(2,0,1); return null; });
            gate.countDown(); a.get(15,TimeUnit.SECONDS); b.get(15,TimeUnit.SECONDS);
            assertThat(average()).isEqualByComparingTo("3");
            apply(1,0,5); apply(2,0,1);
            assertThat(average()).isEqualByComparingTo("3");
        } finally { executor.shutdownNow(); }
    }
    @Test void driverUsesUserIdentityRatherThanProfilePrimaryKey() {
        tx.executeWithoutResult(status -> projection.apply(new ReviewRatingChange(5,"driver",20,0,4,false)));
        assertThat(jdbc.queryForObject("select average_rating from driver_profiles where id=90",BigDecimal.class)).isEqualByComparingTo("4");
    }
    @Test void malformedEventsMissingTargetsAndRetargetingCannotWrite() {
        for (Object invalid : List.of(1.5, "1", -1, new BigDecimal("9223372036854775808"))) {
            assertThatThrownBy(() -> ReviewRatingChange.from(Map.of("reviewId",invalid,"target","restaurant","targetId",10,"revision",0,"rating",5,"deleted",false))).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> projection.apply(new ReviewRatingChange(1,"restaurant",999,0,5,false)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> projection.apply(new ReviewRatingChange(1,"restaurant",10,0,5,false))).isInstanceOf(IllegalStateException.class);
        apply(1,0,5);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> projection.apply(new ReviewRatingChange(1,"restaurant",11,1,1,false)))).isInstanceOf(IllegalArgumentException.class);
        assertThat(average()).isEqualByComparingTo("5");
    }
}
