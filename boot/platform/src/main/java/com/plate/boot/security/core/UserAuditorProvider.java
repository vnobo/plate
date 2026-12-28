package com.plate.boot.security.core;

import com.plate.boot.commons.base.AuditorProvider;
import com.plate.boot.commons.base.UserAuditor;
import com.plate.boot.security.core.user.UsersRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Resolves {@link UserAuditor} details by user code, backed by a cached repository lookup.
 *
 * @author <a href="https://github.com/vnobo">Alex Bob</a>
 */
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "user-auditors")
public class UserAuditorProvider implements AuditorProvider {

    /**
     * Repository for accessing user data.
     */
    private final UsersRepository usersRepository;

    /**
     * Loads the auditor for the given user code from the repository.
     *
     * @param code the unique code used to identify the user, may be {@code null}
     * @return a {@link Mono} emitting the {@link UserAuditor} if found, or an empty {@link Mono}
     */
    @Override
    @Cacheable(key = "#code", condition = "#code != null", unless = "#result == null")
    public Mono<UserAuditor> loadByCode(UUID code) {
        if (code == null) {
            return Mono.empty();
        }
        return this.usersRepository.findByCode(code)
                .map(user -> UserAuditor.of(user.getCode(), user.getName(), user.getTenantCode()));
    }
}
