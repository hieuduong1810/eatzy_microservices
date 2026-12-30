package com.eatzy.restaurant.staff;

import com.eatzy.common.dto.StaffAccount;
import com.eatzy.common.dto.StoreAccess;
import com.eatzy.common.dto.StoreMember;
import com.eatzy.common.exception.IdInvalidException;
import com.eatzy.common.security.StoreRight;
import com.eatzy.common.security.StoreRole;
import com.eatzy.common.util.SecurityUtils;
import com.eatzy.restaurant.client.AuthServiceClient;
import com.eatzy.restaurant.domain.Restaurant;
import com.eatzy.restaurant.domain.RestaurantStaff;
import com.eatzy.restaurant.repository.RestaurantRepository;
import com.eatzy.restaurant.repository.RestaurantStaffRepository;
import com.eatzy.restaurant.service.CatalogAccess;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The people who work for a store. Only its owner adds, changes and locks them. */
@Service
public class StaffService {
    private static final Logger log = LoggerFactory.getLogger(StaffService.class);

    /** More than any store here needs; it keeps the list in one page. */
    static final int MAX_STAFF = 50;

    private final RestaurantStaffRepository staff;
    private final RestaurantRepository restaurants;
    private final AuthServiceClient accounts;

    public StaffService(
            RestaurantStaffRepository staff,
            RestaurantRepository restaurants,
            AuthServiceClient accounts) {
        this.staff = staff;
        this.restaurants = restaurants;
        this.accounts = accounts;
    }

    public record NewStaff(String name, String email, String phoneNumber, String password, StoreRole role) {
        @Override
        public String toString() {
            return "NewStaff[role=" + role + "]";
        }
    }

    /** What is left out stays as it is. */
    public record Change(StoreRole role, Boolean isActive) {}

    public record Staff(
            Long id,
            Long userId,
            String name,
            String email,
            String phoneNumber,
            StoreRole role,
            boolean isActive,
            Instant createdAt) {}

    /** The store of the caller and what they can do there. */
    public StoreAccess access() throws IdInvalidException {
        Long userId = SecurityUtils.getCurrentUserId();
        Restaurant restaurant = storeOf(userId);
        if (Objects.equals(restaurant.getOwnerId(), userId))
            return StoreAccess.of(restaurant.getId(), StoreRole.OWNER);
        return staff.findByUserIdAndActiveTrue(userId)
                .map(member -> StoreAccess.of(member.getRestaurantId(), member.getRole()))
                .orElseThrow(() -> new IdInvalidException("Your store was not found"));
    }

    /** Everybody who works for a store now, the owner first. */
    public List<StoreMember> team(Long restaurantId) throws IdInvalidException {
        Restaurant restaurant =
                restaurants
                        .findById(restaurantId)
                        .orElseThrow(() -> new IdInvalidException("Restaurant not found with id: " + restaurantId));
        var team = new ArrayList<StoreMember>();
        if (restaurant.getOwnerId() != null)
            team.add(new StoreMember(restaurant.getOwnerId(), StoreRole.OWNER));
        for (RestaurantStaff member : staff.findByRestaurantIdAndActiveTrue(restaurantId))
            team.add(new StoreMember(member.getUserId(), member.getRole()));
        return team;
    }

    public List<Staff> list() throws IdInvalidException {
        return withAccounts(staff.findByRestaurantIdOrderById(ownStore().getId()));
    }

    /**
     * The account stays locked until the store knows it: one that belongs nowhere could otherwise open a store of its
     * own.
     */
    public Staff add(NewStaff request) throws IdInvalidException {
        Restaurant restaurant = ownStore();
        requireStaffRole(request.role());
        if (staff.countByRestaurantId(restaurant.getId()) >= MAX_STAFF)
            throw new IdInvalidException("A store can have at most " + MAX_STAFF + " staff accounts");
        StaffAccount account =
                accounts.create(
                        new StaffAccount.Create(
                                request.name(), request.email(), request.phoneNumber(), request.password()));
        RestaurantStaff member;
        try {
            member = staff.saveAndFlush(new RestaurantStaff(restaurant.getId(), account.id(), request.role()));
        } catch (RuntimeException failure) {
            discard(account.id());
            throw failure;
        }
        try {
            accounts.setActive(account.id(), true);
        } catch (RuntimeException failure) {
            // Nobody has seen this account yet, so it can be added again
            staff.delete(member);
            discard(account.id());
            throw failure;
        }
        return staffOf(member, account);
    }

    public Staff change(Long id, Change change) throws IdInvalidException {
        RestaurantStaff member =
                staff.findByIdAndRestaurantId(id, ownStore().getId())
                        .orElseThrow(() -> new IdInvalidException("This staff account was not found"));
        if (change.role() != null) {
            requireStaffRole(change.role());
            member.setRole(change.role());
        }
        Boolean isActive = change.isActive();
        // A lock counts here first, an unlock last: in between the account can do nothing
        if (Boolean.FALSE.equals(isActive)) member.setActive(false);
        member.setUpdatedAt(Instant.now());
        member = staff.saveAndFlush(member);
        if (isActive != null) accounts.setActive(member.getUserId(), isActive);
        if (Boolean.TRUE.equals(isActive) && !member.isActive()) {
            member.setActive(true);
            member = staff.saveAndFlush(member);
        }
        return withAccounts(List.of(member)).get(0);
    }

    private Restaurant ownStore() throws IdInvalidException {
        Restaurant restaurant = storeOf(SecurityUtils.getCurrentUserId());
        CatalogAccess.require(restaurant, StoreRight.MANAGE_STAFF);
        return restaurant;
    }

    private Restaurant storeOf(Long userId) throws IdInvalidException {
        return restaurants
                .findByMember(userId)
                .orElseThrow(() -> new IdInvalidException("Your store was not found"));
    }

    private static void requireStaffRole(StoreRole role) throws IdInvalidException {
        if (role == null || role == StoreRole.OWNER)
            throw new IdInvalidException("Choose what this person does: manager, cashier or kitchen");
    }

    private void discard(Long userId) {
        try {
            accounts.discard(userId);
        } catch (RuntimeException failure) {
            // It stays locked; only its email address cannot be used again
            log.warn("Unused staff account left behind: userId={}", userId);
        }
    }

    private List<Staff> withAccounts(List<RestaurantStaff> members) {
        if (members.isEmpty()) return List.of();
        var known =
                accounts.display(members.stream().map(RestaurantStaff::getUserId).toList()).stream()
                        .collect(Collectors.toMap(StaffAccount::id, Function.identity()));
        return members.stream().map(member -> staffOf(member, known.get(member.getUserId()))).toList();
    }

    private static Staff staffOf(RestaurantStaff member, StaffAccount account) {
        return new Staff(
                member.getId(),
                member.getUserId(),
                account == null ? null : account.name(),
                account == null ? null : account.email(),
                account == null ? null : account.phoneNumber(),
                member.getRole(),
                member.isActive(),
                member.getCreatedAt());
    }
}
