package com.eatzy.restaurant.controller;

import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.restaurant.dto.req.MenuQuoteRequest;
import com.eatzy.restaurant.dto.res.MenuQuoteResponse;
import com.eatzy.restaurant.service.MenuQuoteService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/restaurants")
public class MenuQuoteController {
    private final MenuQuoteService service;
    public MenuQuoteController(MenuQuoteService service) { this.service = service; }

    @PostMapping("/{restaurantId}/quote")
    public MenuQuoteResponse quote(@PathVariable Long restaurantId, @Valid @RequestBody MenuQuoteRequest request)
            throws IdInvalidException {
        return service.quote(restaurantId, request);
    }
}
