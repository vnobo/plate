package com.plate.boot.commons.base;

import java.util.UUID;

/**
 * Request or entity that carries the current tenant scope resolved from the security context.
 * The transient security code is used for query scoping only and is never persisted.
 */
public interface TenantScopeAware {

    /**
     * Returns the tenant scope resolved for the current request, or {@code null} when unscoped.
     *
     * @return the security code, or {@code null}
     */
    UUID getSecurityCode();

    /**
     * Sets the tenant scope resolved for the current request.
     *
     * @param securityCode the security code to set
     */
    void setSecurityCode(UUID securityCode);
}
