package com.plate.boot.security.core;

import com.plate.boot.commons.base.AbstractEntity;
import com.plate.boot.commons.base.UserAuditor;
import com.plate.boot.commons.utils.ContextUtils;
import com.plate.boot.commons.utils.TenantWriteScope;
import lombok.NonNull;
import org.springframework.data.domain.ReactiveAuditorAware;
import org.springframework.data.r2dbc.mapping.event.BeforeConvertCallback;
import org.springframework.data.relational.core.sql.SqlIdentifier;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Implements the {@link ReactiveAuditorAware} interface to provide auditor information
 * about the current user within a reactive context. This class utilizes security details
 * to fetch and wrap them into a {@link UserAuditor} instance, enabling tracking of user actions
 * in an asynchronous environment.
 * <p>
 * The {@link #getCurrentAuditor()} method retrieves the auditor details, mapping them directly
 * from the security context, ensuring that each audit interaction is associated with the correct user.
 *
 * @see ReactiveAuditorAware For the contract on providing auditor information reactively.
 * @see UserAuditor For the structure containing user audit details.
 */
@Component
public class UserAuditorAware implements ReactiveAuditorAware<UserAuditor>, BeforeConvertCallback<AbstractEntity<?>> {

    /**
     * Retrieves the current auditor information as a {@link UserAuditor} wrapped in a non-null {@link Mono}.
     * This method accesses the security details from the execution context and maps them
     * to a {@link UserAuditor} instance using the  method.
     * It is particularly useful for auditing user actions within a reactive workflow.
     *
     * @return A {@link Mono} emitting the {@link UserAuditor} representing the current auditor details,
     * or an empty Mono if the auditor cannot be determined.
     */
    @Override
    public @NonNull Mono<UserAuditor> getCurrentAuditor() {
        return ContextUtils.securityDetails().map(UserAuditor::withDetails);
    }

    /**
     * Enforces the caller's tenant on write: non-system-administrators cannot persist a different
     * {@link AbstractEntity#getTenantCode()}, while system administrators and unauthenticated
     * internal flows keep an explicit tenant or default to the current auditor's tenant.
     *
     * @param entity the entity about to be converted
     * @param table  the target table
     * @return a {@link Mono} emitting the entity with its tenant code resolved
     */
    @Override
    public Mono<AbstractEntity<?>> onBeforeConvert(AbstractEntity<?> entity, SqlIdentifier table) {
        return TenantWriteScope.tenant().flatMap(scope -> {
            if (scope.isPresent()) {
                UUID current = scope.get();
                if (entity.getTenantCode() != null && !current.equals(entity.getTenantCode())) {
                    return Mono.error(TenantWriteScope.forbidden());
                }
                entity.setTenantCode(current);
                return Mono.just(entity);
            }
            if (entity.getTenantCode() != null) {
                return Mono.just(entity);
            }
            return this.getCurrentAuditor()
                    .<AbstractEntity<?>>map(auditor -> {
                        entity.setTenantCode(auditor.tenantCode());
                        return entity;
                    })
                    .defaultIfEmpty(entity);
        });
    }
}