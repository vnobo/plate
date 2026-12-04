package com.plate.boot.security.core;

import com.plate.boot.security.SecurityDetails;
import com.plate.boot.commons.base.UserAuditor;
import com.plate.boot.security.core.user.User;
import com.plate.boot.security.core.user.UsersRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link UserAuditorAware} (no Spring / R2DBC connection required).
 * Cache behaviour is declared with Spring Cache annotations and is covered by the cache abstraction,
 * not by these direct-instantiation tests.
 */
class UserAuditorAwareTest {

    @Test
    void getCurrentAuditorMapsSecurityDetails() {
        UserAuditorAware service = new UserAuditorAware(mock(UsersRepository.class));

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
                })
                .verifyComplete();
    }

    @Test
    void getCurrentAuditorReturnsEmptyWithoutSecurityContext() {
        UserAuditorAware service = new UserAuditorAware(mock(UsersRepository.class));

        StepVerifier.create(service.getCurrentAuditor()).verifyComplete();
    }

    @Test
    void loadByCodeReturnsEmptyWhenCodeIsNull() {
        UsersRepository repository = mock(UsersRepository.class);
        UserAuditorAware service = new UserAuditorAware(repository);

        StepVerifier.create(service.loadByCode(null)).verifyComplete();

        verify(repository, never()).findByCode(any());
    }

    @Test
    void loadByCodeQueriesRepository() {
        UsersRepository repository = mock(UsersRepository.class);
        UserAuditorAware service = new UserAuditorAware(repository);

        UUID code = UUID.randomUUID();
        User user = new User();
        user.setCode(code);
        user.setName("alice");
        when(repository.findByCode(code)).thenReturn(Mono.just(user));

        StepVerifier.create(service.loadByCode(code))
                .assertNext(auditor -> {
                    assertThat(auditor.code()).isEqualTo(code);
                    assertThat(auditor.name()).isEqualTo("alice");
                })
                .verifyComplete();
    }
}
