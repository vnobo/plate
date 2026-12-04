package com.plate.boot.commons.base;

import java.util.UUID;

/**
 * Minimal view of the authenticated principal required by the shared kernel.
 * <p>
 * Lets infrastructure code resolve the current tenant and auditor without depending on the
 * security module's concrete {@code SecurityDetails} type.
 *
 * @author <a href="https://github.com/vnobo">Alex Bob</a>
 */
public interface AuthenticatedUser {

    /**
     * Returns the unique code of the authenticated user.
     *
     * @return the user code
     */
    UUID getCode();

    /**
     * Returns the display name of the authenticated user.
     *
     * @return the user name
     */
    String getName();

    /**
     * Returns the login name of the authenticated user.
     *
     * @return the username
     */
    String getUsername();

    /**
     * Returns the tenant code the request is scoped to.
     *
     * @return the tenant code
     */
    UUID getTenantCode();
}
