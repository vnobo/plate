package com.plate.boot.security.core;

import com.plate.boot.security.core.user.User;
import com.plate.boot.security.core.user.UsersRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link UserAuditorProvider} (no Spring / R2DBC connection required).
 */
class UserAuditorProviderTest {

    @Test
    void loadByCodeReturnsEmptyWhenCodeIsNull() {
        UsersRepository repository = mock(UsersRepository.class);
        UserAuditorProvider provider = new UserAuditorProvider(repository);

        StepVerifier.create(provider.loadByCode(null)).verifyComplete();

        verify(repository, never()).findByCode(any());
    }

    @Test
    void loadByCodeQueriesRepository() {
        UsersRepository repository = mock(UsersRepository.class);
        UserAuditorProvider provider = new UserAuditorProvider(repository);

        UUID code = UUID.randomUUID();
        User user = new User();
        user.setCode(code);
        user.setName("alice");
        when(repository.findByCode(code)).thenReturn(Mono.just(user));

        StepVerifier.create(provider.loadByCode(code))
                .assertNext(auditor -> {
                    assertThat(auditor.code()).isEqualTo(code);
                    assertThat(auditor.name()).isEqualTo("alice");
                })
                .verifyComplete();
    }
}
