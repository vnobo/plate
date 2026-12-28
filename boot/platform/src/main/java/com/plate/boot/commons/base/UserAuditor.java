package com.plate.boot.commons.base;

import java.io.Serializable;
import java.util.UUID;

/**
 * Represents an immutable data structure for auditing user information within an application.
 * This record captures essential details about a user, including a unique code and name,
 * facilitating tracking and logging user actions.
 * <p>
 * The {@code UserAuditor} is part of the shared kernel so that every module can use it as an
 * audit field type without depending on the security module. Conversion from authentication or
 * user entities is performed by the security module via the { UserAuditorAware}.
 *
 * @see Serializable The record implements Serializable for potential persistence or distributed computing needs.
 */
public record UserAuditor(UUID code, String name, UUID tenantCode) implements Serializable {

    /**
     * Creates an instance of {@link UserAuditor} with the specified code and name.
     *
     * @param code The unique code identifying the user within the auditing context.
     * @param name The full name of the user for personal identification in audits.
     */
    public UserAuditor(UUID code, String name) {
        this(code, name, null);
    }

    /**
     * Creates an instance of {@link UserAuditor} with the specified code and name.
     *
     * @param code The unique code identifying the user within the auditing context.
     * @param name The full name of the user for personal identification in audits.
     * @return A new instance of {@link UserAuditor} with a null tenant code.
     */
    public static UserAuditor of(UUID code, String name) {
        return new UserAuditor(code, name);
    }

    /**
     * Creates an instance of {@link UserAuditor} with the specified user details.
     *
     * @param code The unique code identifying the user within the auditing context.
     * @param name The full name of the user for personal identification in audits.
     * @return A new instance of {@link UserAuditor} populated with the provided user details.
     */
    public static UserAuditor of(UUID code, String name, UUID tenantCode) {
        return new UserAuditor(code, name, tenantCode);
    }

    /**
     * Creates a {@link UserAuditor} instance with the specified code and a null name.
     *
     * @param code The unique code identifying the user auditor. Must not be null.
     * @return A new {@link UserAuditor} instance initialized with the given code and a null name.
     * @throws NullPointerException if the provided code is null.
     */
    public static UserAuditor withCode(UUID code) {
        return of(code, null, null);
    }

    /**
     * Creates a {@link UserAuditor} instance from an {@link AuthenticatedUser}.
     *
     * @param user the authenticated principal, must not be null
     * @return a new {@link UserAuditor} populated with the user's code, name and tenant code
     */
    public static UserAuditor withDetails(AuthenticatedUser user) {
        return new UserAuditor(user.getCode(), user.getName(), user.getTenantCode());
    }
}
