package com.eatzy.order.controller;

import com.eatzy.order.service.AdminDashboardReader;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminDashboardController {
    private final AdminDashboardReader reader;
    public AdminDashboardController(AdminDashboardReader reader) {this.reader=reader;}

    @GetMapping("/api/v1/orders/dashboard")
    @PreAuthorize("hasAuthority('AREA_OVERVIEW')")
    public AdminDashboardReader.Dashboard read() {return reader.read();}
}
