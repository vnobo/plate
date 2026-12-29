package com.plate.boot.security.core.group.member;

import com.plate.boot.commons.query.QueryFragment;
import com.plate.boot.commons.utils.DatabaseUtils;
import com.plate.boot.commons.utils.TenantWriteScope;
import com.plate.boot.security.core.group.GroupsRepository;
import com.plate.boot.security.core.user.UsersRepository;
import com.plate.boot.security.core.group.GroupEvent;
import com.plate.boot.security.core.user.UserEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.relational.core.query.Criteria;
import org.springframework.data.relational.core.query.Query;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Service class for managing group members, providing operations to search, page, operate (update or create),
 * save, and delete group members with reactive support.
 * This service utilizes caching mechanisms to improve performance on frequently accessed data and
 * leverages SQL query fragments for dynamic querying capabilities.
 *
 * @see GroupMembersRepository
 */
@Log4j2
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "group-members")
public class GroupMembersService {

    private final GroupMembersRepository memberRepository;
    private final GroupsRepository groupsRepository;
    private final UsersRepository usersRepository;

    /**
     * Search for group members based on the provided request criteria and pagination information.
     *
     * @param request  The search criteria for group members
     * @param pageable Pagination information
     * @return A Flux of GroupMemberRes objects matching the search criteria
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':data'",
            unless = "#result == null || #result.isEmpty()")
    public Flux<GroupMemberRes> search(GroupMemberReq request, Pageable pageable) {
        QueryFragment fragment = request.toParamSql().pageable(pageable);
        return DatabaseUtils.query(fragment.querySql(), fragment, GroupMemberRes.class);
    }

    /**
     * Retrieve group members with pagination support.
     *
     * @param request  The search criteria for group members
     * @param pageable Pagination information
     * @return A Mono containing a Page of GroupMemberRes objects with pagination metadata
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':page'", sync = true)
    public Mono<Page<GroupMemberRes>> page(GroupMemberReq request, Pageable pageable) {
        var searchMono = this.search(request, pageable).collectList();
        QueryFragment fragment = request.toParamSql();
        var countMono = DatabaseUtils.count(fragment.countSql(), fragment);
        return searchMono.zipWith(countMono)
                .map(tuple2 -> new PageImpl<>(tuple2.getT1(), pageable, tuple2.getT2()));
    }

    /**
     * Operate on a group member (create or update based on existence).
     *
     * @param request The group member operation request
     * @return A Mono containing the operated GroupMember
     */
    @CacheEvict(allEntries = true)
    public Mono<GroupMember> operate(GroupMemberReq request) {
        return TenantWriteScope.tenant().flatMap(scope -> {
            if (scope.isEmpty()) {
                var dataMono = DatabaseUtils.ENTITY_TEMPLATE
                        .selectOne(Query.query(request.toCriteria()), GroupMember.class)
                        .defaultIfEmpty(request.toGroupMember());
                return dataMono.flatMap(this::save);
            }
            UUID tenant = scope.get();
            return this.requireMemberTarget(request.getGroupCode(), request.getUserCode(), tenant)
                    .then(Mono.defer(() -> DatabaseUtils.ENTITY_TEMPLATE.selectOne(Query.query(
                                    Criteria.where("groupCode").is(request.getGroupCode())
                                            .and("userCode").is(request.getUserCode())),
                                    GroupMember.class)
                            .defaultIfEmpty(request.toGroupMember())
                            .flatMap(this::save)));
        });
    }

    /**
     * Save a group member, handling both creation and update scenarios.
     *
     * @param groupMember The group member to save
     * @return A Mono containing the saved GroupMember
     */
    public Mono<GroupMember> save(GroupMember groupMember) {
        // Create new group member
        if (groupMember.isNew()) {
            return TenantWriteScope.tenant().flatMap(scope -> {
                if (scope.isEmpty()) {
                    return this.memberRepository.save(groupMember);
                }
                return this.requireMemberTarget(groupMember.getGroupCode(), groupMember.getUserCode(), scope.get())
                        .then(Mono.defer(() -> this.memberRepository.save(groupMember)));
            });
        } else {
            // Update existing group member
            return this.memberRepository.findById(groupMember.getId())
                    .flatMap(old -> TenantWriteScope.tenant().flatMap(scope -> {
                        if (scope.isEmpty()) {
                            return this.memberRepository.save(groupMember);
                        }
                        groupMember.setGroupCode(old.getGroupCode());
                        groupMember.setUserCode(old.getUserCode());
                        return this.requireMemberTarget(old.getGroupCode(), old.getUserCode(), scope.get())
                                .then(Mono.defer(() -> this.memberRepository.save(groupMember)));
                    }));
        }
    }

    /**
     * Delete a group member based on the provided request.
     *
     * @param request The group member deletion request
     * @return A Mono representing completion of the deletion operation
     */
    @CacheEvict(allEntries = true)
    public Mono<Void> delete(GroupMemberReq request) {
        return TenantWriteScope.tenant().flatMap(scope -> {
            if (scope.isEmpty()) {
                return this.memberRepository.delete(request.toGroupMember());
            }
            return this.memberRepository.findById(request.getId())
                    .flatMap(old -> this.requireGroup(old.getGroupCode(), scope.get())
                            .then(Mono.defer(() -> this.memberRepository.delete(old))));
        });
    }

    private Mono<Void> requireMemberTarget(UUID groupCode, UUID userCode, UUID tenantCode) {
        return this.requireGroup(groupCode, tenantCode)
                .then(Mono.defer(() -> this.usersRepository.findByCodeAndTenantCode(userCode, tenantCode)
                        .switchIfEmpty(Mono.error(TenantWriteScope.forbidden()))
                        .then()));
    }

    private Mono<Void> requireGroup(UUID groupCode, UUID tenantCode) {
        return this.groupsRepository.findByCodeAndTenantCode(groupCode, tenantCode)
                .switchIfEmpty(Mono.error(TenantWriteScope.forbidden()))
                .then();
    }

    /**
     * Event listener for user deletion events.
     * Automatically removes group members when a user is deleted.
     *
     * @param event The user deletion event
     */
    @CacheEvict(allEntries = true)
    @EventListener(value = UserEvent.class, condition = "#event.kind.name() == 'DELETE'")
    public void onUserDeletedEvent(UserEvent event) {
        this.memberRepository.deleteByUserCode(event.getEntity().getCode())
                .subscribe(result -> log.info("Deleted user group for user code: {}," +
                                "result count: {}.", event.getEntity().getCode(), result),
                        throwable -> log.error("Failed to delete user group for user code: {}",
                                event.getEntity().getCode(), throwable));
    }

    @CacheEvict(allEntries = true)
    @EventListener(value = GroupEvent.class, condition = "#event.kind.name() == 'DELETE'")
    public void onUserDeletedEvent(GroupEvent event) {
        this.memberRepository.deleteByGroupCode(event.getEntity().getCode())
                .subscribe(result -> log.info("Deleted group members for group code: {}," +
                                " result count: {}.", event.getEntity().getCode(), result),
                        throwable -> log.error("Failed to delete group members for group code: {}",
                                event.getEntity().getCode(), throwable));
    }
}