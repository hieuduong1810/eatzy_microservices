package com.eatzy.auth.domain.res.user;

import java.time.Instant;
import com.eatzy.common.constant.GenderEnum;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ResUserDTO {
    private long id;
    private String name;
    private String email;
    private String phoneNumber;
    private GenderEnum gender;
    private String address;
    private Integer age;
    private Boolean isActive;
    private Instant createdAt;
    private Instant updatedAt;
    private Role role;

    @Getter
    @Setter
    public static class Role {
        private long id;
        private String name;
        private boolean active;
    }
}
