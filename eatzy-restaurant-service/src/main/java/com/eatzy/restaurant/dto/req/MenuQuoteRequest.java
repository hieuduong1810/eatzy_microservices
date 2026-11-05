package com.eatzy.restaurant.dto.req;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public record MenuQuoteRequest(@NotEmpty @Size(max = 100) List<@NotNull @Valid Item> items) {
    public record Item(@NotNull @Positive Long dishId, @NotNull @Min(1) @Max(100) Integer quantity,
                       @Size(max = 30) List<@NotNull @Positive Long> menuOptionIds) {}
}
