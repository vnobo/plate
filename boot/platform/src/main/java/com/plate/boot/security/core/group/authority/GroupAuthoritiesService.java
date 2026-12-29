package com.plate.boot.security.core.group.authority;


import com.plate.boot.commons.utils.DatabaseUtils;
import com.plate.boot.commons.utils.TenantWriteScope;
import com.plate.boot.security.core.group.GroupsRepository;
import com.plate.boot.relational.menus.MenuEvent;
import com.plate.boot.security.core.group.GroupEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Pageable;
import org.springframework.data.relational.core.query.Query;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Set;
import java.util.UUID;

/**
 * Group Authorities Service
 * Provides core business functions for managing group authorities including search, operate (create or update),
 * save, and delete operations with reactive support. This service utilizes caching mechanisms to improve
 * performance on frequently accessed data.
 *
 * @author <a href="https://github.com/vnobo">Alex bob</a>
 */
@Log4j2
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "group-authorities")
public class GroupAuthoritiesService {

    private final GroupAuthoritiesRepository authoritiesRepository;
    private final GroupsRepository groupsRepository;

    /**
     * Search for group authorities based on the provided request criteria and pagination information
     *
     * @param request  The search criteria for group authorities
     * @param pageable Pagination information
     * @return A Flux of GroupAuthority objects matching the search criteria
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':data'",
            unless = "#result == null || #result.isEmpty()")
    public Flux<GroupAuthority> search(GroupAuthorityReq request, Pageable pageable) {
        Query query = Query.query(request.toCriteria()).with(pageable);
        return DatabaseUtils.query(query, GroupAuthority.class);
    }

    /**
     * Operate on a group authority (create or update based on existence)
     *
     * @param request The group authority operation request
     * @return A Mono containing the operated GroupAuthority
     */
    @CacheEvict(allEntries = true)
    public Mono<GroupAuthority> operate(GroupAuthorityReq request) {
        return TenantWriteScope.tenant().flatMap(scope -> {
            if (scope.isEmpty()) {
                return this.operateInternal(request);
            }
            UUID tenant = scope.get();
            return this.requireGroup(request.getGroupCode(), tenant)
                    .then(Mono.defer(() -> this.operateInternal(request)));
        });
    }

    private Mono<GroupAuthority> operateInternal(GroupAuthorityReq request) {
        return this.authoritiesRepository
                .findByGroupCodeAndAuthority(request.getGroupCode(), request.getAuthority())
                .switchIfEmpty(Mono.defer(() -> this.save(request.toGroupAuthority())));
    }

    /**
     * Save a group authority, handling both creation and update scenarios
     *
     * @param groupAuthority The group authority to save
     * @return A Mono containing the saved GroupAuthority
     */
    public Mono<GroupAuthority> save(GroupAuthority groupAuthority) {
        // Create new group authority
        if (groupAuthority.isNew()) {
            return TenantWriteScope.tenant().flatMap(scope -> {
                if (scope.isEmpty()) {
                    return this.authoritiesRepository.save(groupAuthority);
                }
                return this.requireGroup(groupAuthority.getGroupCode(), scope.get())
                        .then(Mono.defer(() -> this.authoritiesRepository.save(groupAuthority)));
            });
        } else {
            // Update existing group authority
            return this.authoritiesRepository.findById(groupAuthority.getId())
                    .flatMap(old -> TenantWriteScope.tenant().flatMap(scope -> {
                        if (scope.isEmpty()) {
                            return this.authoritiesRepository.save(groupAuthority);
                        }
                        groupAuthority.setGroupCode(old.getGroupCode());
                        return this.requireGroup(old.getGroupCode(), scope.get())
                                .then(Mono.defer(() -> this.authoritiesRepository.save(groupAuthority)));
                    }));
        }
    }

    /**
     * Delete a group authority based on the provided request
     *
     * @param request The group authority deletion request
     * @return A Mono representing completion of the deletion operation
     */
    @CacheEvict(allEntries = true)
    public Mono<Void> delete(GroupAuthorityReq request) {
        return TenantWriteScope.tenant().flatMap(scope -> {
            if (scope.isEmpty()) {
                return this.authoritiesRepository.delete(request.toGroupAuthority());
            }
            return this.authoritiesRepository.findById(request.getId())
                    .flatMap(old -> this.requireGroup(old.getGroupCode(), scope.get())
                            .then(Mono.defer(() -> this.authoritiesRepository.delete(old))));
        });
    }

    private Mono<Void> requireGroup(UUID groupCode, UUID tenantCode) {
        return this.groupsRepository.findByCodeAndTenantCode(groupCode, tenantCode)
                .switchIfEmpty(Mono.error(TenantWriteScope.forbidden()))
                .then();
    }

    @CacheEvict(allEntries = true)
    @EventListener(value = GroupEvent.class, condition = "#event.kind.name() == 'DELETE'")
    public void onUserDeletedEvent(GroupEvent event) {
        this.authoritiesRepository.deleteByGroupCode(event.getEntity().getCode())
                .subscribe(res -> log.debug("Deleted group authorities by code [{}], " +
                        "result count [{}].", event.getEntity().getCode(), res));
    }

    @CacheEvict(allEntries = true)
    @EventListener(value = MenuEvent.class, condition = "#event.kind.name() == 'DELETE'")
    public void onMenuDeletedEvent(MenuEvent event) {
        this.authoritiesRepository.deleteByAuthorityIn(Set.of(event.getEntity().getAuthority()))
                .subscribe(res -> log.debug("Deleted group authorities by authority [{}], " +
                        "result count [{}].", event.getEntity().getCode(), res));
    }
}