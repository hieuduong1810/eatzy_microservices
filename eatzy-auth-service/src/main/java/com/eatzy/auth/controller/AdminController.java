package com.eatzy.auth.controller;

import com.eatzy.auth.service.AdminService;
import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Only for a main administrator. */
@RestController
@RequestMapping("/api/v1/users/admins")
@PreAuthorize("hasAuthority('AREA_ADMINS')")
public class AdminController {
    private final AdminService admins;

    public AdminController(AdminService admins) {
        this.admins = admins;
    }

    @GetMapping
    @ApiMessage("Get all admins")
    public List<AdminService.Admin> list() {
        return admins.list();
    }

    @PostMapping
    @ApiMessage("Create an admin")
    public ResponseEntity<AdminService.Admin> create(@RequestBody AdminService.NewAdmin request)
            throws IdInvalidException {
        return ResponseEntity.status(HttpStatus.CREATED).body(admins.create(request));
    }

    @PutMapping("/{id}")
    @ApiMessage("Change or lock an admin")
    public AdminService.Admin change(@PathVariable("id") Long id, @RequestBody AdminService.Change change)
            throws IdInvalidException {
        return admins.change(id, change);
    }
}
