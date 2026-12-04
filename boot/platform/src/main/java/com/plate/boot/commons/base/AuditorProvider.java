package com.plate.boot.commons.base;

import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Supplies fully resolved auditor details for a user code.
 * <p>
 * Declared in the shared kernel so that bean-serialization utilities do not have to depend on
 * the security module's {@code UserAuditorAware} implementation.
 *
 * @author <a href="https://github.com/vnobo">Alex Bob</a>
 */
public interface AuditorProvider {

    /**
     * Resolves the auditor for the given user code.
     *
     * @param code the user code, must not be null
     * @return a {@link Mono} emitting the resolved auditor, or empty when not found
     */
    Mono<UserAuditor> loadByCode(UUID code);
}
