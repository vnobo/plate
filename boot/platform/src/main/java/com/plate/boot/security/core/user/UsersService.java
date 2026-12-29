package com.plate.boot.security.core.user;

import com.plate.boot.commons.exception.RestServerException;
import com.plate.boot.commons.query.QueryFragment;
import com.plate.boot.commons.utils.BeanUtils;
import com.plate.boot.commons.utils.ContextUtils;
import com.plate.boot.commons.utils.DatabaseUtils;
import com.plate.boot.commons.utils.TenantWriteScope;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * User domain service, responsible for querying, creating, modifying, deleting and persisting users.
 *
 * <p>Key responsibilities: dynamic conditional search and pagination based on {@link UserReq}
 * (cached under the {@code users} cache); global case-insensitive username uniqueness check on creation;
 * shared write logic through {@link #operate(UserReq)}, which upgrades the password encoding via
 * {@link org.springframework.security.crypto.password.PasswordEncoder} only when a password is supplied,
 * and preserves the password and account-status flags (expired/locked/credentials-expired) when
 * updating an existing user. All write operations evict the {@code users} cache for consistency.</p>
 *
 * @see UserReq
 * @see UsersRepository
 * @author <a href="https://github.com/vnobo">Alex bob</a>
 */
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "users")
public class UsersService {

    private final PasswordEncoder passwordEncoder;
    private final UsersRepository usersRepository;

    /**
     * Searches for users based on the provided user request and pagination details.
     *
     * @param request  The user request object containing parameters needed for the search.
     * @param pageable The pagination information specifying the page number and size of each page.
     * @return A Flux object containing a stream of UserRes data.
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':data'",
            unless = "#result == null || #result.isEmpty()")
    public Flux<@NonNull UserRes> search(UserReq request, Pageable pageable) {
        QueryFragment queryFragment = request.query().pageable(pageable);
        return DatabaseUtils.query(queryFragment.querySql(), queryFragment, UserRes.class);
    }

    /**
     * Retrieves a paged list of users based on the provided request and pagination settings.
     * <p>
     * This method performs a search from using the given {@link UserReq} and {@link Pageable} parameters,
     * and then retrieves the total count of matching records. The results are then combined into a single
     * {@link Page} object, which includes both the list of users and the total count, allowing for pagination.
     *
     * @param request  The {@link UserReq} object containing the search criteria.
     * @param pageable The {@link Pageable} object defining the pagination settings.
     * @return A {@link Mono} that emits a single {@link Page} object containing the paged list of users and the total count.
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':page'",
            sync = true)
    public Mono<@NonNull Page<@NonNull UserRes>> page(UserReq request, Pageable pageable) {
        var searchMono = this.search(request, pageable).collectList();
        QueryFragment queryFragment = request.query();
        var countMono = DatabaseUtils.count(queryFragment.countSql(), queryFragment);
        return Mono.zip(searchMono, countMono)
                .map(tuple -> new PageImpl<>(tuple.getT1(), pageable, tuple.getT2()));
    }

    /**
     * Adds a new user based on the provided UserReq.
     *
     * <p>This method first checks if a user with the same username already exists in the database.
     * If an existing user is found, a {@link RestServerException} is thrown indicating that the
     * user already exists. If no existing user is found, the request is processed through the
     * {@link #operate(UserReq)} method to create and save the new user entity.</p>
     *
     * @param request A UserReq object containing the details for the new user, including the username which must be unique.
     * @return A Mono that, when subscribed to, emits the newly created User entity upon successful addition,
     * or errors with a RestServerException if the user already exists.
     */
    @CacheEvict(allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public Mono<@NonNull User> add(UserReq request) {
        return TenantWriteScope.resolveForWrite(request.getTenantCode()).flatMap(targetTenant -> {
            request.setTenantCode(targetTenant);
            return this.usersRepository.existsByUsernameIgnoreCase(request.getUsername()).flatMap(exists -> {
                if (exists) {
                    return Mono.error(RestServerException.withStatus(HttpStatus.CONFLICT, "User already exists",
                            new UsernameNotFoundException("User by username [" + request.getUsername() + "] already exists")));
                }
                return this.operate(request);
            });
        });
    }

    /**
     * Modifies an existing user based on the provided UserReq.
     * <p>
     * This method first attempts to find a user by their username in the repository. If the user is not found,
     * a {@link RestServerException} is thrown indicating the absence of the user. Upon finding the user, the
     * request's ID, code, and username are set to match the found user's details (though these typically would
     * be redundant operations given the nature of the method). The modified user is then processed through the
     * {@link #operate(UserReq)} method to apply any necessary updates defined in the request.
     *
     * @param request A UserReq object containing the updated information for the user, primarily identified by their username.
     * @return A Mono that, when subscribed to, emits the updated User entity after modification or throws an exception if the user was not found.
     */
    @CacheEvict(allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public Mono<@NonNull User> modify(UserReq request) {
        return this.findByUsernameScoped(request.getUsername())
                .switchIfEmpty(Mono.error(RestServerException.withStatus(HttpStatus.NOT_FOUND, "User not found",
                        new UsernameNotFoundException("User by username [" + request.getUsername() + "] not found!"))))
                .flatMap(user -> {
                    request.setId(user.getId());
                    request.setCode(user.getCode());
                    request.setTenantCode(user.getTenantCode());
                    request.setUsername(user.getUsername());
                    return this.operate(request);
                });
    }

    /**
     * Operates on a UserReq to process and persist user data.
     *
     * <p>This method enhances the incoming UserReq by upgrading the password encoding if necessary.
     * It then attempts to find an existing user by code from the repository. If the user does not exist,
     * the request is converted into a new User entity. Subsequently, the request's data is copied onto
     * the found or created user, and the user is saved. Finally, the operation triggers a cache clearance
     * to ensure data consistency.</p>
     *
     * @param request The UserReq containing the data to operate on, including the code for user identification
     *                and the password that may require encoding upgrade.
     * @return A Mono emitting the updated or newly created User after the operation is completed.
     *
     * <p>Eviction here covers external callers such as {@code SecurityManager#registerOrModifyUser}.
     * Internal calls from {@link #add} and {@link #modify} are self-invocations that bypass the
     * Spring cache proxy, so those entry methods declare their own eviction annotations.</p>
     */
    @CacheEvict(allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public Mono<@NonNull User> operate(UserReq request) {
        if (StringUtils.hasLength(request.getPassword())) {
            request.setPassword(this.upgradeEncodingIfPassword(request.getPassword()));
        }

        return TenantWriteScope.resolveForWrite(request.getTenantCode()).flatMap(targetTenant -> {
            Mono<User> existingMono = this.findByCodeScoped(request.getCode())
                    .switchIfEmpty(Mono.defer(() -> this.findByUsernameScoped(request.getUsername())));
            return existingMono
                    .switchIfEmpty(Mono.defer(() -> {
                        request.setTenantCode(targetTenant);
                        return Mono.just(request.toUser());
                    }))
                    .flatMap(user -> {
                        UUID tenant = user.getTenantCode() != null ? user.getTenantCode() : targetTenant;
                        request.setTenantCode(tenant);
                        BeanUtils.copyProperties(request, user, true);
                        user.setTenantCode(tenant);
                        return this.save(user);
                    });
        });
    }

    /**
     * Deletes a user based on the provided UserReq.
     *
     * @param request A UserReq object encapsulating the details necessary to identify the user for deletion.
     * @return A Mono<Void> which upon subscription initiates the deletion process asynchronously.
     * The Mono will complete empty when the deletion is successful, or error if the operation fails.
     */
    @CacheEvict(allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public Mono<@NonNull Void> delete(UserReq request) {
        return this.findByCodeScoped(request.getCode())
                .doOnNext(res -> ContextUtils.eventPublisher(UserEvent.delete(res)))
                .flatMap(this.usersRepository::delete);
    }

    /**
     * Saves a user entity. Determines whether the user is new or existing and handles the save operation accordingly.
     * For new users, it directly saves the entity. For existing users, it fetches the old entity, merges selected fields,
     * and then saves the updated entity.
     *
     * @param user The user entity to be saved. Must not be null.
     * @return A Mono emitting the saved User entity after the operation completes successfully.
     * If the user is not found during update, a Mono error with RestServerException is returned.
     */
    public Mono<@NonNull User> save(User user) {
        if (user.isNew()) {
            return this.usersRepository.save(user)
                    .doOnNext(res -> ContextUtils.eventPublisher(UserEvent.insert(res)));
        } else {
            if (user.getId() == null) {
                return Mono.error(RestServerException.withStatus(HttpStatus.BAD_REQUEST, "Id must not be null!",
                        new IllegalArgumentException("User ID must not be null for existing entities")));
            }
            return TenantWriteScope.<User>find(() -> this.usersRepository.findById(user.getId()),
                            tenant -> this.usersRepository.findByIdAndTenantCode(user.getId(), tenant))
                    .switchIfEmpty(Mono.error(RestServerException.withStatus(HttpStatus.NOT_FOUND, "User not found",
                            new IllegalArgumentException("User not found with ID: " + user.getId()))))
                    .flatMap(old -> {
                        user.setTenantCode(old.getTenantCode());
                        user.setPassword(old.getPassword());
                        user.setAccountExpired(old.getAccountExpired());
                        user.setAccountLocked(old.getAccountLocked());
                        user.setCredentialsExpired(old.getCredentialsExpired());
                        return this.usersRepository.save(user);
                    }).doOnNext(res -> ContextUtils.eventPublisher(UserEvent.update(res)));
        }
    }

    private Mono<User> findByCodeScoped(UUID code) {
        return TenantWriteScope.find(() -> this.usersRepository.findByCode(code),
                tenant -> this.usersRepository.findByCodeAndTenantCode(code, tenant));
    }

    private Mono<User> findByUsernameScoped(String username) {
        return TenantWriteScope.find(() -> this.usersRepository.findByUsername(username),
                tenant -> this.usersRepository.findByUsernameAndTenantCode(username, tenant));
    }

    /**
     * Checks if the provided password requires an upgrade in its encoding and upgrades it if necessary.
     * This method utilizes an instance of a PasswordEncoder to determine if the encoding upgrade is needed.
     * If the password is non-empty and the encoder indicates an upgrade is required, the password is re-encoded
     * before being returned. Otherwise, the original password is returned as is.
     *
     * @param password The password string that may need its encoding upgraded.
     * @return The upgraded password if an upgrade was necessary; otherwise, the original password.
     */
    private String upgradeEncodingIfPassword(String password) {
        if (StringUtils.hasLength(password) &&
                this.passwordEncoder.upgradeEncoding(password)) {
            return this.passwordEncoder.encode(password);
        }
        return password;
    }

}