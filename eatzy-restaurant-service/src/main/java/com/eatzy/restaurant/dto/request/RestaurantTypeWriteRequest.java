package com.eatzy.restaurant.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.Data;

/** Keep omitted update fields distinct from an explicit display order of zero. */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class RestaurantTypeWriteRequest {
    private Long id;
    private String name;
    private String slug;
    private String image;
    private Integer displayOrder;
}
