package com.eatzy.payment.dto.request;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.payment.domain.Voucher;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** Nullable fields preserve PATCH-like PUT semantics; counters/version remain server-owned. */
@Getter @Setter
@JsonIgnoreProperties({"version", "remainingQuantity", "remainingUsage", "creatorType", "createdAt", "updatedAt"})
public class ReqVoucherDTO {
    private Long id;
    private String code;
    private String description;
    private String discountType;
    private BigDecimal discountValue;
    private BigDecimal minOrderValue;
    private BigDecimal maxDiscountAmount;
    private Integer usageLimitPerUser;
    private Instant startDate;
    private Instant endDate;
    /** On create: initial stock; on update: signed adjustment, as in the existing API. */
    private Integer totalQuantity;
    private Boolean active;
    private List<Long> restaurantIds;
    private List<RestaurantReference> restaurants;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RestaurantReference(BigDecimal id) {}

    // Bind exact numeric values before converting: Jackson's default integer coercion truncates fractions.
    @JsonSetter("id") public void readId(BigDecimal value) { this.id = exactLong(value); }
    @JsonSetter("totalQuantity") public void readQuantity(BigDecimal value) { this.totalQuantity = exactInteger(value); }
    @JsonSetter("usageLimitPerUser") public void readUsageLimit(BigDecimal value) { this.usageLimitPerUser = exactInteger(value); }
    @JsonSetter("restaurantIds") public void readScope(List<BigDecimal> values) {
        this.restaurantIds = values == null ? null : values.stream().map(ReqVoucherDTO::exactLong).toList();
    }
    private static Long exactLong(BigDecimal value) {
        try { return value == null ? null : value.longValueExact(); }
        catch (ArithmeticException invalid) { throw new IllegalArgumentException("Whole IDs within the long integer range are required"); }
    }
    private static Integer exactInteger(BigDecimal value) {
        try { return value == null ? null : value.intValueExact(); }
        catch (ArithmeticException invalid) { throw new IllegalArgumentException("Whole quantities within the integer range are required"); }
    }

    public Voucher toVoucher() throws IdInvalidException {
        List<Long> scope = restaurantIds;
        if (restaurants != null) {
            if (restaurants.stream().anyMatch(r -> r == null || r.id() == null))
                throw new IdInvalidException("Valid restaurant IDs are required");
            var legacy = restaurants.stream().map(r -> exactLong(r.id())).toList();
            if (scope != null && (scope.size() != legacy.size() || !new java.util.HashSet<>(scope).equals(new java.util.HashSet<>(legacy))))
                throw new IdInvalidException("Conflicting restaurant scope fields");
            scope = legacy;
        }
        return Voucher.builder().id(id).code(code).description(description).discountType(discountType)
                .discountValue(discountValue).minOrderValue(minOrderValue).maxDiscountAmount(maxDiscountAmount)
                .usageLimitPerUser(usageLimitPerUser).startDate(startDate).endDate(endDate)
                .totalQuantity(totalQuantity).active(active).restaurantIds(scope).build();
    }
}
