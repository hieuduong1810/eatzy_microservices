package com.eatzy.order.service;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

class AdminDashboardReaderTest {
    JdbcTemplate sql;
    AdminDashboardReader reader;
    final Instant now=Instant.parse("2026-01-01T01:00:00Z");

    @BeforeEach void setup() {
        sql=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:dashboard-"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa",""));
        sql.execute("create table orders(id bigint primary key,customer_id bigint,restaurant_id bigint,driver_id bigint, "
                +"customer_name_snapshot varchar(255),restaurant_name_snapshot varchar(255),order_status varchar(40),"
                +"workflow_status varchar(40),payment_status varchar(40),total_amount decimal(15,2),created_at timestamp,delivered_at timestamp)");
        reader=new AdminDashboardReader(sql);
    }
    @AfterEach void cleanup(){sql.execute("shutdown");}
    void order(long id,String created,String delivered,String state,String workflow,String payment,String amount,long restaurant) {
        sql.update("insert into orders values(?,18,?,17,'Customer snapshot','Historical restaurant',?,?,?,?,?,?)",
                id,restaurant,state,workflow,payment,new BigDecimal(amount),utc(created),delivered==null?null:utc(delivered));
    }
    Timestamp utc(String instant) {return Timestamp.valueOf(LocalDateTime.ofInstant(Instant.parse(instant),ZoneOffset.UTC));}
    @Test void emptyDatasetHasCompleteZeroBucketsAndNoInventedGrowth() {
        var d=reader.readAt(now);
        assertThat(d.stats().totalOrders()).isZero();
        assertThat(d.stats().totalRevenue()).isEqualByComparingTo("0");
        assertThat(d.stats().revenueGrowth()).isNull();
        assertThat(d.revenueChartData()).hasSize(30).allSatisfy(p->assertThat(p.value()).isEqualByComparingTo("0"));
        assertThat(d.orderTrendData()).hasSize(7);
        assertThat(d.timezone()).isEqualTo("Asia/Ho_Chi_Minh");
    }
    @Test void aggregateIncludesOrdersBeyondAnyClientPageCap() {
        for(int i=1;i<=1005;i++) order(i,"2026-01-01T00:00:00Z","2026-01-01T00:30:00Z","DELIVERED","COMPLETED","PAID","10",1);
        var d=reader.readAt(now);
        assertThat(d.stats().totalOrders()).isEqualTo(1005);
        assertThat(d.stats().completedOrders()).isEqualTo(1005);
        assertThat(d.stats().totalRevenue()).isEqualByComparingTo("10050");
        assertThat(d.recentActivities()).hasSize(8);
        assertThat(d.recentActivities().get(0).id()).isEqualTo("1005");
    }
    @Test void calendarUsesFullDateAndVietnamMidnightAndDeliveryDate() {
        order(1,"2025-12-30T00:00:00Z","2025-12-31T16:59:59Z","DELIVERED","COMPLETED","PAID","100",1);
        order(2,"2025-12-30T00:00:00Z","2025-12-31T17:00:00Z","DELIVERED","COMPLETED","PAID","250",1);
        order(3,"2025-01-01T00:00:00Z","2025-01-01T00:00:00Z","DELIVERED","COMPLETED","PAID","900",1);
        order(4,"2026-01-01T17:00:00Z",null,"PENDING","ACTIVE","UNPAID","99",1);
        var d=reader.readAt(now);
        assertThat(d.stats().todayRevenue()).isEqualByComparingTo("250");
        assertThat(d.stats().revenueGrowth()).isEqualByComparingTo("150");
        assertThat(d.stats().todayOrders()).isZero();
        assertThat(d.revenueChartData().get(29).date()).isEqualTo("2026-01-01");
        assertThat(d.revenueChartData().get(29).value()).isEqualByComparingTo("250");
        assertThat(d.revenueChartData().get(28).value()).isEqualByComparingTo("100");
        assertThat(d.orderTrendData().get(6).value()).isEqualByComparingTo("0");
    }
    @Test void unsettledCancelledAndUnpaidOrdersNeverAppearAsRevenue() {
        order(1,"2026-01-01T00:00:00Z",null,"CANCELLED","CANCELLED","REFUNDED","100",1);
        order(2,"2026-01-01T00:00:00Z",null,"DELIVERED","DELIVER_PENDING","PAID","200",1);
        order(3,"2026-01-01T00:00:00Z",null,"DELIVERED","COMPLETED","UNPAID","300",1);
        order(4,"2026-01-01T00:00:00Z","2026-01-01T00:00:00Z","DELIVERED","COMPLETED","PAID","400",2);
        var d=reader.readAt(now);
        assertThat(d.stats().completedOrders()).isEqualTo(1);
        assertThat(d.stats().totalRevenue()).isEqualByComparingTo("400");
        assertThat(d.stats().averageOrderValue()).isEqualByComparingTo("400");
        assertThat(d.topRestaurants()).hasSize(1);
        assertThat(d.topRestaurants().get(0).id()).isEqualTo("2");
        assertThat(d.stats().totalCustomers()).isEqualTo(1);
    }
    @Test void topStoresAreBoundedAndStableForEqualRevenue() {
        for(int i=7;i>=1;i--) order(i,"2026-01-01T00:00:00Z","2026-01-01T00:00:00Z","DELIVERED","COMPLETED","PAID","100",i);
        var d=reader.readAt(now);
        assertThat(d.topRestaurants()).extracting(AdminDashboardReader.Store::id).containsExactly("1","2","3","4","5");
        assertThat(d.topRestaurants().get(0).name()).isEqualTo("Historical restaurant");
    }
}
