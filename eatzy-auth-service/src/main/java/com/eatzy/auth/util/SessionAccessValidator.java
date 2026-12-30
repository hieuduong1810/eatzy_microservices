package com.eatzy.auth.util;

import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.res.auth.AccountState;

import org.springframework.security.oauth2.jwt.*;

public final class SessionAccessValidator {
    private SessionAccessValidator() {}

    public static void validate(Jwt token, User user) {
        var role = user == null ? null : user.getRole();
        validateAccount(
                token,
                user == null
                        ? null
                        : new AccountState(
                                user.getId(),
                                user.getEmail(),
                                user.getName(),
                                user.getIsActive(),
                                user.isAccountBlocked(),
                                user.getSessionId(),
                                role == null ? null : role.getId(),
                                role == null ? null : role.getName(),
                                role == null ? null : role.isActive(),
                                user.getAdminAreas()));
    }

    public static void validateAccount(Jwt token, AccountState account) {
        Object claim = token.getClaim("user");
        String claimedId =
                claim instanceof java.util.Map<?, ?> identity
                        ? java.util.Objects.toString(identity.get("id"), "")
                        : "";
        if (!"access".equals(token.getClaimAsString("token_use"))
                || account == null
                || !Boolean.TRUE.equals(account.active())
                || !Boolean.FALSE.equals(account.blocked())
                || !java.util.Objects.equals(account.email(), token.getSubject())
                || !java.util.Objects.toString(account.id(), "").equals(claimedId)
                || !Boolean.TRUE.equals(account.roleActive())
                || account.sessionId() == null
                || !account.sessionId().equals(token.getClaimAsString("session_id"))
                || !SecurityUtil.authorities(account.roleName(), true)
                        .equals(token.getClaimAsStringList("permission")))
            throw new BadJwtException("Account, role or session is no longer authorized");
    }
}
