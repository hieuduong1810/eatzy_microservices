package com.eatzy.common.dto;

/** The account behind a member of staff, between the restaurant and the auth service. */
public record StaffAccount(Long id, String name, String email, String phoneNumber) {
    /** What a new one is made of. */
    public record Create(String name, String email, String phoneNumber, String password) {
        @Override
        public String toString() {
            return "StaffAccount.Create[password hidden]";
        }
    }
}
