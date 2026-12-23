package com.eatzy.auth.domain.res.customerProfile;

import com.eatzy.common.constant.GenderEnum;
import java.time.LocalDate;

/** Scalar DTO projection: no User entity, credentials or inverse profile hydration. */
public record CustomerPageRow(
        Long id, LocalDate dateOfBirth, String hometown,
        Long userId, String userName, String userPhoneNumber, Boolean userIsActive,
        GenderEnum userGender, Integer userAge, String userAddress) {}
