package com.plate.boot.security.core.tenant.member;

import com.plate.boot.commons.query.QueryFragment;
import com.plate.boot.commons.utils.DatabaseUtils;
import com.plate.boot.commons.utils.TenantWriteScope;
import com.plate.boot.security.core.tenant.TenantEvent;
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
import org.springframework.data.relational.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Service class for handling tenant member operations.
 * Provides methods for searching, paging, saving, and deleting tenant members.
 * Also handles user deletion events to clean up tenant member data.
 * <p>
 * Author: <a href="https://github.com/vnobo">Alex bob</a>
 */
@Log4j2
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "tenant-members")
public class TenantMembersService {

    /**
     * Repository for tenant member operations.
     */
    private final TenantMembersRepository tenantMembersRepository;

    /**
     * Searches for tenant members based on the provided request and pageable parameters.
     *
     * @param request  the tenant member request containing search criteria
     * @param pageable the pagination information
     * @return a Flux of TenantMemberRes objects matching the search criteria
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':data'",
            unless = "#result == null || #result.isEmpty()")
    public Flux<TenantMemberRes> search(TenantMemberReq request, Pageable pageable) {
        QueryFragment fragment = request.toParamSql().pageable(pageable);
        return DatabaseUtils.query(fragment.querySql(), fragment, TenantMemberRes.class);
    }

    /**
     * Retrieves a paginated list of tenant members based on the provided request and pageable parameters.
     *
     * @param request  the tenant member request containing search criteria
     * @param pageable the pagination information
     * @return a Mono of Page containing TenantMemberRes objects
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':page'", sync = true)
    public Mono<Page<TenantMemberRes>> page(TenantMemberReq request, Pageable pageable) {
        var searchMono = this.search(request, pageable).collectList();
        QueryFragment queryFragment = request.toParamSql();
        Mono<Long> countMono = DatabaseUtils.count(queryFragment.countSql(), queryFragment);
        return searchMono.zipWith(countMono)
                .map(tuple2 -> new PageImpl<>(tuple2.getT1(), pageable, tuple2.getT2()));
    }

    /**
     * Saves or updates a tenant member based on the provided request.
     * If the tenant member does not exist, it creates a new one.
     * Also updates the user's default tenant status.
     *
     * @param request the tenant member request containing the details to save
     * @return a Mono of the saved TenantMember object
     */
    @CacheEvict(allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public Mono<TenantMember> operate(TenantMemberReq request) {
        return TenantWriteScope.stamp(request).flatMap(scoped -> {
            var tenantMemberMono = DatabaseUtils.ENTITY_TEMPLATE
                    .selectOne(Query.query(scoped.toCriteria()), TenantMember.class)
                    .switchIfEmpty(Mono.defer(() -> Mono.just(scoped.toMemberTenant())))
                    .flatMap(old -> {
                        old.setTenantCode(scoped.getTenantCode());
                        old.setEnabled(true);
                        return this.tenantMembersRepository.save(old);
                    });
            return userDefaultTenant(scoped.getUserCode(), scoped.getTenantCode()).then(tenantMemberMono);
        });
    }

    /**
     * Updates the default tenant status for a user within the target tenant.
     * Sets the user's memberships in that tenant to disabled before enabling the target one.
     *
     * @param userCode   the unique identifier of the user
     * @param tenantCode the tenant boundary for the update
     * @return a Mono indicating completion of the update operation
     */
    private Mono<Void> userDefaultTenant(UUID userCode, UUID tenantCode) {
        Query query = Query.query(Criteria.where("userCode").is(userCode).and("tenantCode").is(tenantCode));
        Update update = Update.update("enabled", false);
        return DatabaseUtils.ENTITY_TEMPLATE.update(TenantMember.class).matching(query).apply(update).then();
    }

    /**
     * Deletes a tenant member based on the provided request.
     *
     * @param request the tenant member request containing the ID of the tenant member to delete
     * @return a Mono indicating completion of the delete operation
     */
    public Mono<Void> delete(TenantMemberReq request) {
        return TenantWriteScope.tenant().flatMap(scope -> {
            if (scope.isEmpty()) {
                return this.tenantMembersRepository.delete(request.toMemberTenant());
            }
            return this.tenantMembersRepository.findByIdAndTenantCode(request.getId(), scope.get())
                    .flatMap(this.tenantMembersRepository::delete);
        });
    }

    /**
     * Handles tenant deletion events to clean up tenant member data.
     * Deletes all tenant members associated with the deleted tenant.
     *
     * @param event the tenant deletion event
     */
    @CacheEvict(allEntries = true)
    @EventListener(value = TenantEvent.class, condition = "#event.kind.name() == 'DELETE'")
    public void onUserDeletedEvent(TenantEvent event) {
        this.tenantMembersRepository.deleteByTenantCode(event.getEntity().getCode())
                .subscribe(result -> log.info("Deleted tenant user for tenant code: {}," +
                                "result count: {}.", event.getEntity().getCode(), result),
                        throwable -> log.error("Failed to delete tenant user for tenant code: {}",
                                event.getEntity().getCode(), throwable));
    }

    /**
     * Handles user deletion events to clean up tenant member data.
     * Deletes tenant members associated with the deleted user.
     *
     * @param event the user deletion event
     */
    @CacheEvict(allEntries = true)
    @EventListener(value = UserEvent.class, condition = "#event.kind.name() == 'DELETE'")
    public void onUserDeletedEvent(UserEvent event) {
        this.tenantMembersRepository.deleteByUserCode(event.getEntity().getCode())
                .subscribe(result -> log.info("Deleted user tenant for user code: {}," +
                                "result count: {}.", event.getEntity().getCode(), result),
                        throwable -> log.error("Failed to delete user tenant for user code: {}",
                                event.getEntity().getCode(), throwable));
    }
}