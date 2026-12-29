package com.plate.boot.relational.menus;


import com.plate.boot.commons.exception.RestServerException;
import com.plate.boot.commons.utils.BeanUtils;
import com.plate.boot.commons.utils.ContextUtils;
import com.plate.boot.commons.utils.DatabaseUtils;
import com.plate.boot.commons.utils.TenantWriteScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.relational.core.query.Query;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Service class for managing {@link Menu} entities.
 * <p>
 * This class provides methods to perform CRUD operations on menu items.
 * It interacts with the data access layer to retrieve and persist menu data.
 * </p>
 *
 * @author <a href="https://github.com/vnobo">Alex Bob</a>
 */
@Log4j2
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "menus")
public class MenusService {
    /**
     * Prefix for authority roles.
     */
    public final static String AUTHORITY_PREFIX = "ROLE_";

    private final MenusRepository menusRepository;

    /**
     * Searches for menus based on the provided request and pageable information.
     * Caches the result using a generated cache key.
     *
     * @param request  The menu request containing search criteria.
     * @param pageable The pagination information.
     * @return A Flux of Menu entities matching the search criteria.
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':data'",
            unless = "#result == null || #result.isEmpty()")
    public Flux<Menu> search(MenuReq request, Pageable pageable) {
        Query query = Query.query(request.toCriteria()).with(pageable).sort(Sort.by("sortNo"));
        return DatabaseUtils.query(query, Menu.class);
    }

    /**
     * Retrieves a paginated list of menus based on the provided request and pageable information.
     * Combines the search results with the total count of matching menus.
     *
     * @param request  The menu request containing search criteria.
     * @param pageable The pagination information.
     * @return A Mono of Page containing Menu entities.
     */
    @Cacheable(key = "T(com.plate.boot.commons.utils.BeanUtils).cacheKey(#request,#pageable) + ':page'", sync = true)
    public Mono<Page<Menu>> page(MenuReq request, Pageable pageable) {
        var searchMono = this.search(request, pageable).collectList();
        Query query = Query.query(request.toCriteria());
        var countMono = DatabaseUtils.count(query, Menu.class);
        return searchMono.zipWith(countMono)
                .map(tuple2 -> new PageImpl<>(tuple2.getT1(), pageable, tuple2.getT2()));
    }

    /**
     * Adds a new menu based on the provided request.
     * Checks for the existence of a menu with the same criteria before adding.
     *
     * @param request The menu request containing the details of the menu to be added.
     * @return A Mono of the added Menu entity.
     */
    @Transactional(rollbackFor = Exception.class)
    public Mono<Menu> add(MenuReq request) {
        log.debug("Menu add request: {}", request);
        return TenantWriteScope.resolveForWrite(request.getTenantCode()).flatMap(targetTenant -> {
            request.setTenantCode(targetTenant);
            var existsMono = this.menusRepository.findByTenantCodeAndAuthority(targetTenant, request.getAuthority());
            existsMono = existsMono.flatMap(_ -> Mono.error(RestServerException.withStatus(HttpStatus.CONFLICT,
                    "Add menu[" + request.getName() + "] is exists",
                    new IllegalArgumentException("The menu already exists, please try another name. is params: "
                            + request.getAuthority()))));
            return existsMono.switchIfEmpty(Mono.defer(() -> this.operate(request)));
        });
    }

    /**
     * Modifies an existing menu based on the provided request.
     * Checks for the existence of the menu before modifying.
     *
     * @param request The menu request containing the details of the menu to be modified.
     * @return A Mono of the modified Menu entity.
     */
    @Transactional(rollbackFor = Exception.class)
    public Mono<Menu> modify(MenuReq request) {
        log.debug("Menu update request: {}", request);
        var oldMunuMono = this.findByCodeScoped(request.getCode())
                .switchIfEmpty(Mono.error(RestServerException.withStatus(HttpStatus.NOT_FOUND,
                        "Modify menu [" + request.getName() + "] is empty",
                        new IllegalArgumentException("The menu does not exist, please choose another name. is code: "
                                + request.getCode()))));
        return oldMunuMono.flatMap(old -> {
            request.setId(old.getId());
            request.setTenantCode(old.getTenantCode());
            request.setAuthority(old.getAuthority());
            return this.operate(request);
        });
    }

    /**
     * Saves a menu entity based on the provided request.
     *
     * @param request The menu request containing the details of the menu to be saved.
     * @return A Mono of the saved Menu entity.
     */
    @CacheEvict(allEntries = true)
    public Mono<Menu> operate(MenuReq request) {
        log.debug("Menu operate request: {}", request);
        return TenantWriteScope.resolveForWrite(request.getTenantCode()).flatMap(targetTenant -> {
            Mono<Menu> existingMono = this.findByCodeScoped(request.getCode())
                    .switchIfEmpty(Mono.defer(() -> this.menusRepository
                            .findByTenantCodeAndAuthority(targetTenant, request.getAuthority())));
            return existingMono
                    .switchIfEmpty(Mono.defer(() -> {
                        request.setTenantCode(targetTenant);
                        return Mono.just(request.toMenu());
                    }))
                    .flatMap(menu -> {
                        UUID tenant = menu.getTenantCode() != null ? menu.getTenantCode() : targetTenant;
                        request.setTenantCode(tenant);
                        BeanUtils.copyProperties(request, menu, true);
                        menu.setTenantCode(tenant);
                        return this.save(menu);
                    });
        });
    }

    /**
     * Saves a menu entity.
     * If the menu is new, it is inserted; otherwise, it is updated.
     *
     * @param menu The menu entity to be saved.
     * @return A Mono of the saved Menu entity.
     */
    public Mono<Menu> save(Menu menu) {
        if (menu.isNew()) {
            return this.menusRepository.save(menu)
                    .doOnNext((res) -> ContextUtils.eventPublisher(MenuEvent.insert(res)));
        } else {
            return TenantWriteScope.<Menu>find(() -> this.menusRepository.findById(menu.getId()),
                            tenant -> this.menusRepository.findByIdAndTenantCode(menu.getId(), tenant))
                    .switchIfEmpty(Mono.error(RestServerException.withStatus(HttpStatus.NOT_FOUND,
                            "Menu [" + menu.getCode() + "] not found",
                            new IllegalArgumentException("The menu to update does not exist, code: "
                                    + menu.getCode()))))
                    .flatMap(old -> {
                        menu.setCode(old.getCode());
                        menu.setTenantCode(old.getTenantCode());
                        menu.setCreatedAt(old.getCreatedAt());
                        return this.menusRepository.save(menu);
                    }).doOnNext((res) -> ContextUtils.eventPublisher(MenuEvent.update(res)));
        }
    }

    /**
     * Deletes a menu based on the provided request.
     * If the tenant code is "0", associated authorities are also deleted.
     *
     * @param request The menu request containing the details of the menu to be deleted.
     * @return A Mono indicating completion of the delete operation.
     */
    @CacheEvict(allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public Mono<Void> delete(MenuReq request) {
        log.warn("Delete menu request: {}", request);
        return this.findByCodeScoped(request.getCode())
                .doOnNext(res -> ContextUtils.eventPublisher(MenuEvent.delete(res)))
                .flatMap(this.menusRepository::delete);
    }

    private Mono<Menu> findByCodeScoped(UUID code) {
        return TenantWriteScope.find(() -> this.menusRepository.findByCode(code),
                tenant -> this.menusRepository.findByCodeAndTenantCode(code, tenant));
    }
}