package com.plate.boot.config;

import com.plate.boot.relational.dictionaries.DictionariesService;
import com.plate.boot.relational.logger.LoggersService;
import com.plate.boot.relational.menus.MenusService;
import com.plate.boot.security.core.UserAuditorProvider;
import com.plate.boot.security.core.group.GroupsService;
import com.plate.boot.security.core.group.authority.GroupAuthoritiesService;
import com.plate.boot.security.core.group.member.GroupMembersService;
import com.plate.boot.security.core.tenant.TenantsService;
import com.plate.boot.security.core.tenant.member.TenantMembersService;
import com.plate.boot.security.core.user.UsersService;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Guards the Spring Cache migration: every migrated read method must be cacheable and every
 * write path must evict its cache. Reflection keeps this test independent of Redis and Docker.
 */
class SpringCacheMigrationTest {

    private static final Map<Class<?>, String> CACHE_NAMES = Map.of(
            GroupsService.class, "groups",
            GroupMembersService.class, "group-members",
            TenantMembersService.class, "tenant-members",
            GroupAuthoritiesService.class, "group-authorities",
            MenusService.class, "menus",
            LoggersService.class, "loggers",
            DictionariesService.class, "dictionaries",
            UserAuditorProvider.class, "user-auditors",
            UsersService.class, "users",
            TenantsService.class, "tenants");

    private static final Map<Class<?>, String[]> READS = Map.of(
            GroupsService.class, new String[]{"search", "page"},
            GroupMembersService.class, new String[]{"search", "page"},
            TenantMembersService.class, new String[]{"search", "page"},
            GroupAuthoritiesService.class, new String[]{"search"},
            MenusService.class, new String[]{"search", "page"},
            LoggersService.class, new String[]{"search", "page"},
            DictionariesService.class, new String[]{"search", "page", "findByType",
                    "findEnabledByType", "findChildren"},
            UserAuditorProvider.class, new String[]{"loadByCode"},
            UsersService.class, new String[]{"search", "page"},
            TenantsService.class, new String[]{"search", "page"});

    private static final Map<Class<?>, String[]> WRITES = Map.of(
            UsersService.class, new String[]{"add", "modify", "operate", "delete"},
            TenantsService.class, new String[]{"operate", "delete", "save"},
            GroupsService.class, new String[]{"operate", "delete"},
            GroupMembersService.class, new String[]{"operate", "delete", "onUserDeletedEvent"},
            TenantMembersService.class, new String[]{"operate", "onUserDeletedEvent"},
            GroupAuthoritiesService.class, new String[]{"operate", "delete", "onUserDeletedEvent",
                    "onMenuDeletedEvent"},
            MenusService.class, new String[]{"operate", "delete"},
            LoggersService.class, new String[]{"operate"},
            DictionariesService.class, new String[]{"add", "modify", "operate", "delete"});

    private static Method publicMethod(Class<?> type, String name) {
        return java.util.Arrays.stream(type.getMethods())
                .filter(method -> method.getName().equals(name)
                        && method.getDeclaringClass() != Object.class)
                .findFirst().orElse(null);
    }

    @Test
    void everyMigratedServiceDeclaresItsCacheName() {
        CACHE_NAMES.forEach((type, _) -> assertThat(type.getAnnotation(CacheConfig.class))
                .as(type.getSimpleName()).isNotNull());
        CACHE_NAMES.forEach((type, name) -> assertThat(type.getAnnotation(CacheConfig.class).cacheNames())
                .as(type.getSimpleName()).containsExactly(name));
    }

    @Test
    void everyReadMethodIsCacheable() {
        READS.forEach((type, methods) -> {
            for (String name : methods) {
                assertThat(publicMethod(type, name)).as(type.getSimpleName() + "#" + name)
                        .isNotNull();
                assertThat(publicMethod(type, name).isAnnotationPresent(Cacheable.class))
                        .as(type.getSimpleName() + "#" + name).isTrue();
            }
        });
    }

    @Test
    void everyWriteMethodEvictsItsCache() {
        WRITES.forEach((type, methods) -> {
            for (String name : methods) {
                assertThat(publicMethod(type, name)).as(type.getSimpleName() + "#" + name)
                        .isNotNull();
                assertThat(publicMethod(type, name).isAnnotationPresent(CacheEvict.class))
                        .as(type.getSimpleName() + "#" + name).isTrue();
            }
        });
    }

    @Test
    void noCacheableMethodCombinesSyncWithUnless() {
        READS.forEach((type, methods) -> {
            for (String name : methods) {
                Cacheable cacheable = publicMethod(type, name).getAnnotation(Cacheable.class);
                assertThat(cacheable.sync() && !cacheable.unless().isEmpty())
                        .as(type.getSimpleName() + "#" + name).isFalse();
            }
        });
    }

    @Test
    void searchAndPageDoNotShareCacheKeys() {
        READS.forEach((type, methods) -> {
            boolean hasSearch = Arrays.asList(methods).contains("search");
            boolean hasPage = Arrays.asList(methods).contains("page");
            if (hasSearch && hasPage) {
                String searchKey = publicMethod(type, "search").getAnnotation(Cacheable.class).key();
                String pageKey = publicMethod(type, "page").getAnnotation(Cacheable.class).key();
                assertThat(searchKey).as(type.getSimpleName() + "#search key").isNotEqualTo(pageKey);
            }
        });
    }

    @Test
    void legacyCacheBaseClassIsGone() {
        assertThatThrownBy(() -> Class.forName("com.plate.boot.commons.base.AbstractCache"))
                .isInstanceOf(ClassNotFoundException.class);
    }
}
