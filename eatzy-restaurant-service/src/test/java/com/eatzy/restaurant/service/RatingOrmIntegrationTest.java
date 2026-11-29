package com.eatzy.restaurant.service;

import static org.assertj.core.api.Assertions.*;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.repository.RestaurantRepository;
import java.math.BigDecimal;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@SpringJUnitConfig(StockReservationIntegrationTest.Config.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RatingOrmIntegrationTest {
    @Autowired RestaurantRepository restaurants;
    @Autowired PlatformTransactionManager manager;
    @Autowired DataSource source;
    @Test void editingNameDoesNotOverwriteRatingCommittedAfterEntityWasRead() {
        var row = restaurants.saveAndFlush(Restaurant.builder().name("Before").slug("rating-orm")
                .averageRating(new BigDecimal("1.00")).build());
        var jdbc = new JdbcTemplate(source);
        var outer = new TransactionTemplate(manager);
        outer.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        outer.executeWithoutResult(status -> {
            var stale = restaurants.findById(row.getId()).orElseThrow();
            var inner = new TransactionTemplate(manager);
            inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            // This lightweight ORM fixture uses Hibernate's default camelCase naming.
            inner.executeWithoutResult(other -> jdbc.update("update restaurants set averageRating=5 where id=?", row.getId()));
            stale.setName("After"); restaurants.saveAndFlush(stale);
        });
        assertThat(restaurants.findById(row.getId()).orElseThrow().getName()).isEqualTo("After");
        assertThat(jdbc.queryForObject("select averageRating from restaurants where id=?",BigDecimal.class,row.getId())).isEqualByComparingTo("5");
    }
}
