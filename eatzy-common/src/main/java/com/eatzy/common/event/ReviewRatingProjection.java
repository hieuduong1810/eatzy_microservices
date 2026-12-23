package com.eatzy.common.event;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Plain helper, never component-scanned. Caller owns a READ_COMMITTED DB transaction. */
public final class ReviewRatingProjection {
    private final JdbcTemplate jdbc;
    public ReviewRatingProjection(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void apply(ReviewRatingChange change) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Rating projection requires a transaction");
        boolean restaurant = "restaurant".equals(change.target());
        String table = restaurant ? "restaurants" : "driver_profiles";
        String key = restaurant ? "id" : "user_id";
        // Serialize updates for a target before reading any review projection. Other targets proceed independently.
        if (jdbc.queryForList("select id from " + table + " where " + key + "=? for update", Long.class, change.targetId()).isEmpty())
            throw new IllegalArgumentException("Rating target does not exist");
        var previous = jdbc.queryForList("select target_id,revision from review_rating_projection where review_id=? for update", change.reviewId());
        if (!previous.isEmpty()) {
            var row = previous.get(0);
            if (((Number) row.get("target_id")).longValue() != change.targetId())
                throw new IllegalArgumentException("Review target cannot change");
            if (((Number) row.get("revision")).longValue() >= change.revision()) return;
        }
        jdbc.update("insert into review_rating_projection (review_id,target_id,revision,rating) values (?,?,?,?) "
                        + "on duplicate key update revision=values(revision),rating=values(rating)",
                change.reviewId(), change.targetId(), change.revision(), change.rating());
        var stars = jdbc.queryForObject("select count(rating),coalesce(sum(rating),0),"
                        + "coalesce(sum(case when rating=1 then 1 else 0 end),0),"
                        + "coalesce(sum(case when rating=2 then 1 else 0 end),0),"
                        + "coalesce(sum(case when rating=3 then 1 else 0 end),0),"
                        + "coalesce(sum(case when rating=4 then 1 else 0 end),0),"
                        + "coalesce(sum(case when rating=5 then 1 else 0 end),0) "
                        + "from review_rating_projection where target_id=?",
                (rs, index) -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7)},
                change.targetId());
        BigDecimal average = stars[0] == 0 ? new BigDecimal("0.00")
                : BigDecimal.valueOf(stars[1]).divide(BigDecimal.valueOf(stars[0]), 2, RoundingMode.HALF_UP);
        if (restaurant)
            jdbc.update("update restaurants set average_rating=?,one_star_count=?,two_star_count=?,three_star_count=?,four_star_count=?,five_star_count=? where id=?",
                    average, Math.toIntExact(stars[2]), Math.toIntExact(stars[3]), Math.toIntExact(stars[4]), Math.toIntExact(stars[5]), Math.toIntExact(stars[6]), change.targetId());
        else jdbc.update("update driver_profiles set average_rating=? where user_id=?", average, change.targetId());
    }
}
