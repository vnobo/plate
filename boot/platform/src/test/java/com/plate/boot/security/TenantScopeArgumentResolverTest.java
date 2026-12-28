package com.plate.boot.security;

import com.plate.boot.commons.base.AuthenticatedUser;
import com.plate.boot.relational.dictionaries.DictionaryReq;
import com.plate.boot.security.core.user.UserReq;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.plate.boot.commons.utils.ContextUtils.RULE_ADMINISTRATORS;

/**
 * Tests for {@link TenantScopeArgumentResolver} through the WebFlux argument-resolution chain.
 */
class TenantScopeArgumentResolverTest {

    private final UUID tenantCode = UUID.randomUUID();

    @Test
    void stampsTenantForNonAdministrator() {
        this.client(this.authentication("ROLE_USER"))
                .get().uri("/probe")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo(this.tenantCode + "|null");
    }

    @Test
    void leavesSecurityCodeUnsetForSystemAdministrator() {
        this.client(this.authentication(RULE_ADMINISTRATORS))
                .get().uri("/probe")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo("null|null");
    }

    @Test
    void systemAdministratorCanNarrowByTenantCode() {
        UUID requestedTenant = UUID.randomUUID();
        this.client(this.authentication(RULE_ADMINISTRATORS))
                .get().uri(uri -> uri.path("/probe").queryParam("tenantCode", requestedTenant.toString()).build())
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo("null|" + requestedTenant);
    }

    @Test
    void doesNotStampRequestBody() {
        this.client(this.authentication("ROLE_USER"))
                .post().uri("/probe")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"username\":\"bob\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo("null|null");
    }

    @Test
    void stampsTenantForNonAbstractEntityQuery() {
        this.client(this.authentication("ROLE_USER"))
                .get().uri("/dictionary")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo(this.tenantCode + "|null");
    }

    @Test
    void leavesSecurityCodeUnsetWithoutAuthentication() {
        this.client(null)
                .get().uri("/probe")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo("null|null");
    }

    private WebTestClient client(Authentication authentication) {
        WebTestClient.ControllerSpec spec = WebTestClient.bindToController(new ProbeController())
                .argumentResolvers(configurer -> configurer.addCustomResolver(new TenantScopeArgumentResolver()));
        if (authentication == null) {
            return spec.build();
        }
        return spec.webFilter((exchange, chain) -> chain.filter(exchange)
                        .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication)))
                .build();
    }

    private Authentication authentication(String... authorities) {
        AuthenticatedUser principal = new AuthenticatedUser() {
            @Override
            public UUID getCode() {
                return UUID.randomUUID();
            }

            @Override
            public String getName() {
                return "tester";
            }

            @Override
            public String getUsername() {
                return "tester";
            }

            @Override
            public UUID getTenantCode() {
                return tenantCode;
            }
        };
        return new UsernamePasswordAuthenticationToken(principal, null,
                AuthorityUtils.createAuthorityList(authorities));
    }

    @RestController
    static class ProbeController {

        private static String describe(UserReq request) {
            return request.getSecurityCode() + "|" + request.getTenantCode();
        }

        @GetMapping("/probe")
        Mono<String> query(UserReq request) {
            return Mono.just(describe(request));
        }

        @PostMapping("/probe")
        Mono<String> body(@RequestBody UserReq request) {
            return Mono.just(describe(request));
        }

        @GetMapping("/dictionary")
        Mono<String> dictionary(DictionaryReq request) {
            return Mono.just(request.getSecurityCode() + "|" + request.getTenantCode());
        }
    }
}
