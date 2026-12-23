package com.eatzy.auth.domain.res.user;

import com.eatzy.auth.domain.Role;
import com.eatzy.common.constant.GenderEnum;
import java.time.Instant;

/** Closed projection: listing users must not hydrate credentials or inverse profile associations. */
public interface UserPageView {
    Long getId();
    String getName();
    String getEmail();
    String getPhoneNumber();
    GenderEnum getGender();
    String getAddress();
    Integer getAge();
    Boolean getIsActive();
    Instant getCreatedAt();
    Instant getUpdatedAt();
    Role getRole();
}
