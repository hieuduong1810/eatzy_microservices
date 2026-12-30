package com.eatzy.restaurant.staff;

import com.eatzy.common.annotation.ApiMessage;
import com.eatzy.common.dto.StoreAccess;
import com.eatzy.common.dto.StoreMember;
import com.eatzy.common.exception.IdInvalidException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The people of a store. The store always comes from the token. */
@RestController
@RequestMapping("/api/v1")
public class StaffController {
    private final StaffService staff;

    public StaffController(StaffService staff) {
        this.staff = staff;
    }

    @GetMapping("/restaurants/my/access")
    @ApiMessage("What I can do at my store")
    public StoreAccess access() throws IdInvalidException {
        return staff.access();
    }

    @GetMapping("/restaurants/my/staff")
    @ApiMessage("Staff of my store")
    public List<StaffService.Staff> list() throws IdInvalidException {
        return staff.list();
    }

    @PostMapping("/restaurants/my/staff")
    @ApiMessage("Add a staff account")
    public ResponseEntity<StaffService.Staff> add(@RequestBody StaffService.NewStaff request)
            throws IdInvalidException {
        return ResponseEntity.status(HttpStatus.CREATED).body(staff.add(request));
    }

    @PutMapping("/restaurants/my/staff/{id}")
    @ApiMessage("Change or lock a staff account")
    public StaffService.Staff change(@PathVariable("id") Long id, @RequestBody StaffService.Change change)
            throws IdInvalidException {
        return staff.change(id, change);
    }

    /** Who hears about the orders of a store. */
    @GetMapping("/internal/restaurants/{id}/team")
    @PreAuthorize("hasRole('INTERNAL_COMMUNICATION')")
    public List<StoreMember> team(@PathVariable("id") Long id) throws IdInvalidException {
        return staff.team(id);
    }
}
