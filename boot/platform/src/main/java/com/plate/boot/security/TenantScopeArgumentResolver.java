package com.plate.boot.security;

import com.plate.boot.commons.base.AuthenticatedUser;
import com.plate.boot.commons.base.TenantScopeAware;
import org.jspecify.annotations.NonNull;
import org.springframework.core.MethodParameter;
import org.springframework.core.ReactiveAdapterRegistry;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.reactive.BindingContext;
import org.springframework.web.reactive.result.method.annotation.ModelAttributeMethodArgumentResolver;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import static com.plate.boot.commons.utils.ContextUtils.RULE_ADMINISTRATORS;

/**
 * Stamps the current tenant onto {@link TenantScopeAware#getSecurityCode()} for request-bound query
 * objects, unless the caller holds the system administrator authority.
 * System administrators leave {@code securityCode} unset so queries can span all tenants,
 * optionally narrowed by an explicit {@code tenantCode} parameter.
 */
final class TenantScopeArgumentResolver extends ModelAttributeMethodArgumentResolver {

    TenantScopeArgumentResolver() {
        super(ReactiveAdapterRegistry.getSharedInstance(), true);
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return TenantScopeAware.class.isAssignableFrom(parameter.getParameterType())
                && !parameter.hasParameterAnnotation(RequestBody.class)
                && !parameter.hasParameterAnnotation(ModelAttribute.class)
                && super.supportsParameter(parameter);
    }

    @Override
    public Mono<Object> resolveArgument(@NonNull MethodParameter parameter, @NonNull BindingContext bindingContext,
                                        @NonNull ServerWebExchange exchange) {
        return super.resolveArgument(parameter, bindingContext, exchange)
                .flatMap(argument -> ReactiveSecurityContextHolder.getContext()
                        .map(context -> this.scope(argument, context.getAuthentication()))
                        .defaultIfEmpty(argument));
    }

    private Object scope(Object argument, Authentication authentication) {
        if (!(argument instanceof TenantScopeAware scoped) || authentication == null) {
            return argument;
        }
        boolean admin = AuthorityUtils.authorityListToSet(authentication.getAuthorities())
                .contains(RULE_ADMINISTRATORS);
        if (!admin && authentication.getPrincipal() instanceof AuthenticatedUser principal) {
            scoped.setSecurityCode(principal.getTenantCode());
        }
        return argument;
    }

}
