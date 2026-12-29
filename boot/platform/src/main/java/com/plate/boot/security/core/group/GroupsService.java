package com.plate.boot.security.core.group;

import com.plate.boot.commons.query.QueryFragment;
import com.plate.boot.commons.utils.BeanUtils;
import com.plate.boot.commons.utils.ContextUtils;
import com.plate.boot.commons.utils.DatabaseUtils;
import com.plate.boot.commons.utils.TenantWriteScope;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

/**
 * Group Service Class
 * Provides core business functions such as create, delete, update, query, pagination query,
 * and conditional search for user groups
 *
 * @author <a href="https://github.com/vnobo">Alex bob</a>
 */
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "groups")
public class GroupsService {

    private final GroupsRepository groupsRepository;

    /**
     * Search for group information based on conditions
     *
     * @param request  Search condition request object
     * @param pageable Pagination parameters
     * @return Stream of group information that meets the conditions
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':data'",
            unless = "#result == null || #result.isEmpty()")
    public Flux<Group> search(GroupReq request, Pageable pageable) {
        QueryFragment queryFragment = request.query().pageable(pageable);
        return DatabaseUtils.query(queryFragment.querySql(), queryFragment, Group.class);
    }

    /**
     * Paginated query of group information
     *
     * @param request  Query condition request object
     * @param pageable Pagination parameters
     * @return Paginated results containing group information
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':page'", sync = true)
    public Mono<Page<Group>> page(GroupReq request, Pageable pageable) {
        var searchMono = this.search(request, pageable).collectList();
        QueryFragment queryFragment = request.query();
        var countMono = DatabaseUtils.count(queryFragment.countSql(), queryFragment);

        return searchMono.zipWith(countMono)
                .map(tuple2 -> new PageImpl<>(tuple2.getT1(), pageable, tuple2.getT2()));
    }

    /**
     * Operate on group (create or update)
     *
     * @param request Group operation request object
     * @return Operated group information
     */
    @CacheEvict(allEntries = true)
    public Mono<Group> operate(GroupReq request) {
        return TenantWriteScope.resolveForWrite(request.getTenantCode()).flatMap(targetTenant -> {
            Mono<Group> dataMono = TenantWriteScope.<Group>find(() -> this.groupsRepository.findByCode(request.getCode()),
                            tenant -> this.groupsRepository.findByCodeAndTenantCode(request.getCode(), tenant))
                    .switchIfEmpty(Mono.defer(() -> {
                        request.setTenantCode(targetTenant);
                        return Mono.just(request.toGroup());
                    }));
            return dataMono.flatMap(data -> {
                UUID tenant = data.getTenantCode() != null ? data.getTenantCode() : targetTenant;
                request.setTenantCode(tenant);
                BeanUtils.copyProperties(request, data, true);
                data.setTenantCode(tenant);
                return this.save(data);
            });
        });
    }

    /**
     * Delete group
     *
     * @param request Group deletion request object
     * @return Asynchronous response with empty result
     */
    @CacheEvict(allEntries = true)
    public Mono<Void> delete(GroupReq request) {
        return TenantWriteScope.<Group>find(() -> this.groupsRepository.findByCode(request.getCode()),
                        tenant -> this.groupsRepository.findByCodeAndTenantCode(request.getCode(), tenant))
                .doOnNext(res -> ContextUtils.eventPublisher(GroupEvent.delete(res)))
                .delayElement(Duration.ofSeconds(2))
                .flatMap(this.groupsRepository::delete);
    }

    /**
     * Save group information
     *
     * @param group Group object
     * @return Saved group information
     */
    public Mono<Group> save(Group group) {
        // Add new group
        if (group.isNew()) {
            return this.groupsRepository.save(group)
                    .doOnNext(res -> ContextUtils.eventPublisher(GroupEvent.insert(res)));
        } else {
            // Update group, preserving creation time and code information
            return TenantWriteScope.<Group>find(() -> this.groupsRepository.findById(group.getId()),
                            tenant -> this.groupsRepository.findByIdAndTenantCode(group.getId(), tenant))
                    .flatMap(old -> {
                        group.setCreatedAt(old.getCreatedAt());
                        group.setCode(old.getCode());
                        group.setTenantCode(old.getTenantCode());
                        return this.groupsRepository.save(group);
                    })
                    .doOnNext(res -> ContextUtils.eventPublisher(GroupEvent.update(res)));
        }
    }

}