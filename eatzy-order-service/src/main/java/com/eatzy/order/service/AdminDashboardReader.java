package com.eatzy.order.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Aggregates the complete order dataset; never sums a capped DTO page or performs display RPCs. */
@Service
public class AdminDashboardReader {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String SETTLED =
            "order_status='DELIVERED' and workflow_status='COMPLETED' and payment_status='PAID'";
    private final JdbcTemplate sql;

    public AdminDashboardReader(JdbcTemplate sql) { this.sql = sql; }

    public record Stats(BigDecimal totalRevenue, BigDecimal todayRevenue, BigDecimal revenueGrowth,
                        long totalOrders, long todayOrders, BigDecimal orderGrowth, long activeOrders,
                        long completedOrders, long totalCustomers, long totalRestaurants,
                        long activeDrivers, BigDecimal userGrowth, BigDecimal averageOrderValue) {}
    public record Point(String date, String label, BigDecimal value) {}
    public record Store(String id, String name, BigDecimal revenue, String type, String image) {}
    public record Activity(String id, String type, String description, Instant timestamp, String status) {}
    public record Dashboard(String timezone, Instant generatedAt, Stats stats, List<Point> revenueChartData,
                            List<Point> orderTrendData, List<Store> topRestaurants,
                            List<Activity> recentActivities) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Dashboard read() { return readAt(Instant.now()); }

    Dashboard readAt(Instant now) {
        LocalDate today = now.atZone(ZONE).toLocalDate();
        Timestamp start = timestamp(today), tomorrow = timestamp(today.plusDays(1)), yesterday = timestamp(today.minusDays(1));
        var counts = sql.queryForMap("""
                select count(*) total_orders,
                  count(distinct customer_id) customers, count(distinct restaurant_id) restaurants,
                  count(distinct driver_id) drivers,
                  coalesce(sum(case when order_status not in ('DELIVERED','CANCELLED','REJECTED') then 1 else 0 end),0) active_orders,
                  coalesce(sum(case when created_at>=? and created_at<? then 1 else 0 end),0) today_orders,
                  coalesce(sum(case when created_at>=? and created_at<? then 1 else 0 end),0) yesterday_orders
                from orders
                """, start, tomorrow, yesterday, start);
        var money = sql.queryForMap("select count(*) completed_orders, coalesce(sum(total_amount),0) total_revenue, "
                + "coalesce(sum(case when delivered_at>=? and delivered_at<? then total_amount else 0 end),0) today_revenue, "
                + "coalesce(sum(case when delivered_at>=? and delivered_at<? then total_amount else 0 end),0) yesterday_revenue "
                + "from orders where " + SETTLED, start, tomorrow, yesterday, start);
        long completed = number(money,"completed_orders");
        BigDecimal revenue = decimal(money,"total_revenue"), todayRevenue = decimal(money,"today_revenue");
        long todayCount = number(counts,"today_orders");
        var stats = new Stats(revenue,todayRevenue,growth(todayRevenue,decimal(money,"yesterday_revenue")),
                number(counts,"total_orders"),todayCount,growth(BigDecimal.valueOf(todayCount),decimal(counts,"yesterday_orders")),
                number(counts,"active_orders"),completed,number(counts,"customers"),number(counts,"restaurants"),
                number(counts,"drivers"),null,completed==0 ? BigDecimal.ZERO : revenue.divide(BigDecimal.valueOf(completed),2,RoundingMode.HALF_UP));
        var revenueDays = days(today,30,"delivered_at","sum(total_amount)",SETTLED);
        var orderDays = days(today,7,"created_at","count(*)","1=1");
        var stores = sql.query("select restaurant_id, max(restaurant_name_snapshot) name, sum(total_amount) revenue "
                + "from orders where " + SETTLED + " and restaurant_id is not null group by restaurant_id "
                + "order by revenue desc, restaurant_id asc limit 5", (r,n)-> {
                    String id = Long.toString(r.getLong("restaurant_id")), name=r.getString("name");
                    return new Store(id,name==null||name.isBlank()?"Restaurant #"+id:name,r.getBigDecimal("revenue"),"Delivered GMV","");
                });
        var recent = sql.query("select id,customer_name_snapshot,created_at,order_status from orders "
                + "order by created_at desc,id desc limit 8", (r,n)->new Activity(Long.toString(r.getLong("id")),"order",
                "Order #"+r.getLong("id")+" · "+Objects.toString(r.getString("customer_name_snapshot"),"Customer"),
                r.getTimestamp("created_at")==null?null:r.getTimestamp("created_at").toLocalDateTime().toInstant(ZoneOffset.UTC),r.getString("order_status")));
        return new Dashboard(ZONE.getId(),now,stats,revenueDays,orderDays,stores,recent);
    }

    private List<Point> days(LocalDate today,int length,String column,String aggregate,String predicate) {
        // Column/aggregate/predicate are constants above, never request parameters.
        Map<LocalDate,BigDecimal> values = new HashMap<>();
        sql.query("select cast(timestampadd(hour,7,"+column+") as date) day_key,"+aggregate+" amount "
                + "from orders where "+predicate+" and "+column+">=? and "+column+"<? "
                + "group by cast(timestampadd(hour,7,"+column+") as date)",r->{
                    values.put(r.getDate("day_key").toLocalDate(),r.getBigDecimal("amount"));
                },timestamp(today.minusDays(length-1L)),timestamp(today.plusDays(1)));
        List<Point> result = new ArrayList<>();
        for(int i=length-1;i>=0;i--) {
            LocalDate day=today.minusDays(i);
            result.add(new Point(day.toString(),day.format(DateTimeFormatter.ofPattern("dd/MM")),values.getOrDefault(day,BigDecimal.ZERO)));
        }
        return List.copyOf(result);
    }

    // SQL DATETIME stores UTC wall time. Preserve that wall time even on a non-UTC developer JVM.
    private static Timestamp timestamp(LocalDate day) {
        return Timestamp.valueOf(day.atStartOfDay(ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime());
    }
    private static long number(Map<String,Object> row,String key) {return ((Number)row.get(key)).longValue();}
    private static BigDecimal decimal(Map<String,Object> row,String key) {return new BigDecimal(row.get(key).toString());}
    static BigDecimal growth(BigDecimal current,BigDecimal previous) {
        return previous.signum()==0?null:current.subtract(previous).multiply(BigDecimal.valueOf(100)).divide(previous,2,RoundingMode.HALF_UP);
    }
}
