package com.plate.boot.security.core;

import com.plate.boot.commons.base.AbstractEntity;
import com.plate.boot.commons.base.AuthenticatedUser;
import com.plate.boot.commons.base.UserAuditor;
import com.plate.boot.security.SecurityDetails;
import com.plate.boot.security.core.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.data.relational.core.sql.SqlIdentifier;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.plate.boot.commons.utils.ContextUtils.DEFAULT_UUID_CODE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link UserAuditorAware} (no Spring / R2DBC connection required).
 * Cache behaviour is declared with Spring Cache annotations and is covered by the cache abstraction,
 * not by these direct-instantiation tests.
 */
class UserAuditorAwareTest {

    private static Authentication authentication(UUID tenantCode) {
        AuthenticatedUser principal = mock(AuthenticatedUser.class);
        when(principal.getCode()).thenReturn(UUID.randomUUID());
        when(principal.getName()).thenReturn("alice");
        when(principal.getTenantCode()).thenReturn(tenantCode);
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(principal);
        return authentication;
    }

    @Test
    void getCurrentAuditorMapsSecurityDetails() {
        UserAuditorAware service = new UserAuditorAware();

        UUID code = UUID.randomUUID();
        SecurityDetails details = new SecurityDetails(List.of(), Map.of("username", "admin"), "username");
        details.setCode(code);
        details.setUsername("admin");

        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(details);

        Mono<UserAuditor> auditor = service.getCurrentAuditor()
                .contextWrite(ReactiveSecurityContextHolder.withSecurityContext(
                        Mono.just(new SecurityContextImpl(authentication))));

        StepVerifier.create(auditor)
                .assertNext(result -> {
                    assertThat(result.code()).isEqualTo(code);
                    assertThat(result.name()).isEqualTo("admin");
                    assertThat(result.tenantCode()).isEqualTo(DEFAULT_UUID_CODE);
                })
                .verifyComplete();
    }

    @Test
    void onBeforeConvertDefaultsTenantCodeFromAuditor() {
        UserAuditorAware service = new UserAuditorAware();
        UUID tenantCode = UUID.randomUUID();
        User entity = new User();

        Mono<AbstractEntity<?>> result = service.onBeforeConvert(entity,
                        SqlIdentifier.unquoted("se_users"))
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication(tenantCode)));

        StepVerifier.create(result)
                .assertNext(converted -> assertThat(converted.getTenantCode()).isEqualTo(tenantCode))
                .verifyComplete();
    }

    @Test
    void onBeforeConvertKeepsExplicitTenantCodeForSystemAdministrator() {
        UserAuditorAware service = new UserAuditorAware();
        UUID explicitTenant = UUID.randomUUID();
        User entity = new User();
        entity.setTenantCode(explicitTenant);

        Authentication admin = authentication(UUID.randomUUID());
        org.mockito.Mockito.doReturn(List.of(
                new org.springframework.security.core.authority.SimpleGrantedAuthority(
                        "ROLE_SYSTEM_ADMINISTRATORS"))).when(admin).getAuthorities();

        Mono<AbstractEntity<?>> result = service.onBeforeConvert(entity,
                        SqlIdentifier.unquoted("se_users"))
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(admin));

        StepVerifier.create(result)
                .assertNext(converted -> assertThat(converted.getTenantCode()).isEqualTo(explicitTenant))
                .verifyComplete();
    }

    @Test
    void onBeforeConvertRejectsExplicitOtherTenantForNonAdmin() {
        UserAuditorAware service = new UserAuditorAware();
        UUID currentTenant = UUID.randomUUID();
        User entity = new User();
        entity.setTenantCode(UUID.randomUUID());

        Mono<AbstractEntity<?>> result = service.onBeforeConvert(entity,
                        SqlIdentifier.unquoted("se_users"))
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication(currentTenant)));

        StepVerifier.create(result)
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(com.plate.boot.commons.exception.RestServerException.class))
                .verify();
    }

    @Test
    void onBeforeConvertLeavesTenantCodeUnsetWithoutSecurityContext() {
        UserAuditorAware service = new UserAuditorAware();
        User entity = new User();

        StepVerifier.create(service.onBeforeConvert(entity, SqlIdentifier.unquoted("se_users")))
                .assertNext(converted -> assertThat(converted.getTenantCode()).isNull())
                .verifyComplete();
    }

    @Test
    void getCurrentAuditorReturnsEmptyWithoutSecurityContext() {
        UserAuditorAware service = new UserAuditorAware();

        StepVerifier.create(service.getCurrentAuditor()).verifyComplete();
    }

}
