package com.plate.boot.security;

import com.plate.boot.commons.query.QueryFragment;
import com.plate.boot.commons.utils.DatabaseUtils;
import com.plate.boot.security.core.group.authority.GroupAuthority;
import com.plate.boot.security.core.group.member.GroupMemberRes;
import com.plate.boot.security.core.tenant.member.TenantMemberRes;
import com.plate.boot.security.core.user.User;
import com.plate.boot.security.core.user.authority.UserAuthority;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Cached read queries used by {@link SecurityManager}.
 *
 * <p>Keeping these queries in a separate bean avoids Spring Cache self-invocation: the login path
 * assembles a principal by calling several of them, and each call must go through the cache proxy.
 * Cached values are the materialised lists, matching the previous cache-aside behaviour.</p>
 */
@Component
@CacheConfig(cacheNames = "security-manager")
public class SecurityQueryCache {

    /**
     * Loads users matching an OAuth2 binding.
     *
     * @param bindType the OAuth2 provider name
     * @param openid   the provider's user identifier
     * @return the matching users
     */
    @Cacheable(key = "'OAUTH2_' + #bindType + '_' + #openid",
            unless = "#result == null || #result.isEmpty()", sync = true)
    public Mono<List<User>> loadByOauth2(String bindType, String openid) {
        QueryFragment fragment = QueryFragment.from("se_users").column("*")
                .where("extend->'oauth2'->:bindType->>'openid'::varchar = :openid");
        fragment.put("bindType", bindType);
        fragment.put("openid", openid);
        return DatabaseUtils.query(fragment.querySql(), fragment, User.class).collectList();
    }

    /**
     * Loads a user by username, case-insensitively.
     *
     * @param username the login name
     * @return the matching users
     */
    @Cacheable(key = "#username", unless = "#result == null || #result.isEmpty()", sync = true)
    public Mono<List<User>> loadByUsername(String username) {
        return DatabaseUtils.query(
                org.springframework.data.relational.core.query.Query.query(
                        org.springframework.data.relational.core.query.Criteria.where("username")
                                .is(username).ignoreCase(true)), User.class).collectList();
    }

    /**
     * Loads the group memberships of a user.
     *
     * @param userCode the user code
     * @return the group memberships
     */
    @Cacheable(key = "'USER_GROUPS-' + #userCode",
            unless = "#result == null || #result.isEmpty()", sync = true)
    public Mono<List<GroupMemberRes>> loadGroups(UUID userCode) {
        QueryFragment fragment = QueryFragment.from("se_group_members a", "join se_groups b on a.group_code=b.code")
                .column("a.*", "b.name", "b.extend").where("a.user_code = :userCode");
        fragment.put("userCode", userCode);
        return DatabaseUtils.query(fragment.querySql(), fragment, GroupMemberRes.class).collectSortedList();
    }

    /**
     * Loads the tenant memberships of a user.
     *
     * @param userCode the user code
     * @return the tenant memberships
     */
    @Cacheable(key = "'USER_TENANTS-' + #userCode",
            unless = "#result == null || #result.isEmpty()", sync = true)
    public Mono<List<TenantMemberRes>> loadTenants(UUID userCode) {
        QueryFragment fragment = QueryFragment.from("se_tenant_members a", "join se_tenants b on a.tenant_code=b.code")
                .column("a.*", "b.name", "b.extend").where("a.user_code = :userCode");
        fragment.put("userCode", userCode);
        return DatabaseUtils.query(fragment.querySql(), fragment, TenantMemberRes.class).collectSortedList();
    }

    /**
     * Loads the authorities granted directly to a user.
     *
     * @param userCode the user code
     * @return the granted authorities
     */
    @Cacheable(key = "'USER_AUTHORITIES-' + #userCode",
            unless = "#result == null || #result.isEmpty()", sync = true)
    public Mono<List<GrantedAuthority>> getAuthorities(UUID userCode) {
        QueryFragment fragment = QueryFragment.from("se_authorities").column("*").where("user_code = :userCode");
        fragment.put("userCode", userCode);
        return DatabaseUtils.query(fragment.querySql(), fragment, UserAuthority.class)
                .cast(GrantedAuthority.class).collectList();
    }

    /**
     * Loads the authorities inherited from a user's groups.
     *
     * @param userCode the user code
     * @return the inherited authorities
     */
    @Cacheable(key = "'GROUP_AUTHORITIES-' + #userCode",
            unless = "#result == null || #result.isEmpty()", sync = true)
    public Mono<List<GrantedAuthority>> getGroupAuthorities(UUID userCode) {
        QueryFragment fragment = QueryFragment.from("se_group_authorities ga",
                        "join se_group_members gm on ga.group_code = gm.group_code",
                        "join se_users su on gm.user_code = su.code",
                        "join se_groups sg on gm.group_code = sg.code and sg.tenant_code = su.tenant_code")
                .column("ga.*").where("gm.user_code = :userCode");
        fragment.put("userCode", userCode);
        return DatabaseUtils.query(fragment.querySql(), fragment, GroupAuthority.class)
                .cast(GrantedAuthority.class).collectList();
    }
}
