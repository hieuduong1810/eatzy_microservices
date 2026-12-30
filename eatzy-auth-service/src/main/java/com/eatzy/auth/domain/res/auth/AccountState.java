package com.eatzy.auth.domain.res.auth;
/** Private session-validation snapshot: no passwords, refresh tokens, KYC or lazy entities. */
public record AccountState(
        Long id,
        String email,
        String name,
        Boolean active,
        Boolean blocked,
        @com.fasterxml.jackson.annotation.JsonIgnore String sessionId,
        Long roleId,
        String roleName,
        Boolean roleActive,
        String adminAreas) {
    public AccountState(
            Long id,
            String email,
            String name,
            Boolean active,
            Boolean blocked,
            String sessionId,
            Long roleId,
            String roleName,
            Boolean roleActive) {
        this(id, email, name, active, blocked, sessionId, roleId, roleName, roleActive, null);
    }
}
