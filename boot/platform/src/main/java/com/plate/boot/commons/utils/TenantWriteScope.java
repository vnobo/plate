package com.plate.boot.commons.utils;

import com.plate.boot.commons.base.AbstractEntity;
import com.plate.boot.commons.base.AuthenticatedUser;
import com.plate.boot.commons.exception.RestServerException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.plate.boot.commons.utils.ContextUtils.DEFAULT_UUID_CODE;
import static com.plate.boot.commons.utils.ContextUtils.RULE_ADMINISTRATORS;

/**
 * Resolves the tenant boundary for write and delete operations from the reactive security context.
 * Non-system-administrators are pinned to their own tenant; system administrators and trusted
 * non-request flows (no security context, e.g. OAuth2 registration) may target an explicit tenant.
 */
public final class TenantWriteScope {

    private TenantWriteScope() {
    }

    /**
     * Returns the enforced tenant for the current caller, or {@link Optional#empty()} when unscoped
     * (system administrator or no authentication context).
     *
     * @return the enforced tenant UUID wrapped in an {@link Optional}
     */
    public static Mono<Optional<UUID>> tenant() {
        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .filter(Objects::nonNull)
                .flatMap(TenantWriteScope::resolveTenant)
                .defaultIfEmpty(Optional.empty());
    }

    /**
     * Resolves the tenant to use for a new record or a duplicate-key lookup. Non-administrators must
     * match their own tenant (or omit the value); an omitted tenant defaults to {@link #DEFAULT_UUID_CODE}.
     *
     * @param requestedTenant the tenant supplied by the caller, may be {@code null}
     * @return a {@link Mono} emitting the validated target tenant
     */
    public static Mono<UUID> resolveForWrite(UUID requestedTenant) {
        return tenant().map(scope -> {
            if (scope.isPresent()) {
                UUID current = scope.get();
                if (requestedTenant != null && !current.equals(requestedTenant)) {
                    throw forbidden();
                }
                return current;
            }
            return requestedTenant != null ? requestedTenant : DEFAULT_UUID_CODE;
        });
    }

    /**
     * Stamps the validated tenant onto a mutable request and clears any transient query scope.
     *
     * @param target the request to stamp
     * @param <T>    entity or request extending {@link AbstractEntity}
     * @return a {@link Mono} emitting the stamped request
     */
    public static <T extends AbstractEntity<?>> Mono<T> stamp(T target) {
        return resolveForWrite(target.getTenantCode()).map(tenant -> {
            target.setTenantCode(tenant);
            target.setSecurityCode(null);
            return target;
        });
    }

    /**
     * Runs a repository lookup with a tenant predicate for scoped callers and without it for
     * system administrators or unauthenticated internal flows.
     *
     * @param unscoped  lookup without a tenant predicate
     * @param scoped    lookup applying the given tenant UUID
     * @param <T>       result type
     * @return a {@link Mono} emitting the lookup result when found
     */
    public static <T> Mono<T> find(Supplier<Mono<T>> unscoped, Function<UUID, Mono<T>> scoped) {
        return tenant().flatMap(scope -> scope.map(scoped::apply).orElseGet(unscoped));
    }

    /**
     * Creates a 403 exception for cross-tenant writes or missing tenant context.
     *
     * @return the forbidden exception
     */
    public static RestServerException forbidden() {
        return RestServerException.withStatus(HttpStatus.FORBIDDEN,
                "Cross-tenant write is not allowed", new IllegalArgumentException("Tenant mismatch"));
    }

    private static Mono<Optional<UUID>> resolveTenant(Authentication authentication) {
        boolean admin = AuthorityUtils.authorityListToSet(authentication.getAuthorities())
                .contains(RULE_ADMINISTRATORS);
        if (admin) {
            return Mono.just(Optional.empty());
        }
        if (authentication.getPrincipal() instanceof AuthenticatedUser principal
                && principal.getTenantCode() != null) {
            return Mono.just(Optional.of(principal.getTenantCode()));
        }
        return Mono.error(forbidden());
    }
}
