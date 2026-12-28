package com.plate.boot.security;

import com.plate.boot.commons.query.QueryFragment;
import com.plate.boot.commons.utils.DatabaseUtils;
import com.plate.boot.relational.dictionaries.DictionaryReq;
import com.plate.boot.relational.menus.MenuReq;
import com.plate.boot.security.core.group.member.GroupMemberReq;
import com.plate.boot.security.core.tenant.member.TenantMemberReq;
import com.plate.boot.security.core.user.authority.UserAuthorityReq;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.r2dbc.convert.R2dbcConverter;
import org.springframework.data.relational.core.query.Criteria;

import java.util.UUID;

import static com.plate.boot.commons.utils.ContextUtils.DEFAULT_UUID_CODE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies that every request criteria builder scopes rows by the resolved tenant.
 */
class TenantCriteriaTest {

    private R2dbcConverter savedConverter;

    @BeforeEach
    void setUpConverter() {
        this.savedConverter = DatabaseUtils.R2DBC_CONVERTER;
        R2dbcConverter stub = mock(R2dbcConverter.class);
        when(stub.writeValue(any(), any(org.springframework.data.core.TypeInformation.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        DatabaseUtils.R2DBC_CONVERTER = stub;
    }

    @AfterEach
    void tearDownConverter() {
        DatabaseUtils.R2DBC_CONVERTER = this.savedConverter;
    }

    @Test
    void dictionaryReqScopesBySecurityCode() {
        UUID tenant = UUID.randomUUID();
        DictionaryReq req = new DictionaryReq();
        req.setSecurityCode(tenant);

        QueryFragment.Condition condition = QueryFragment.Condition.of(req.toCriteria());

        assertThat(condition.toSql()).contains("tenant_code IN");
        assertThat(condition).containsEntry("tenantCode0", tenant)
                .containsEntry("tenantCode1", DEFAULT_UUID_CODE);
    }

    @Test
    void menuReqScopesBySecurityCode() {
        UUID tenant = UUID.randomUUID();
        MenuReq req = new MenuReq();
        req.setSecurityCode(tenant);

        QueryFragment.Condition condition = QueryFragment.Condition.of(req.toCriteria());

        assertThat(condition.toSql()).contains("tenant_code IN");
        assertThat(condition).containsEntry("tenantCode0", tenant)
                .containsEntry("tenantCode1", DEFAULT_UUID_CODE);
    }

    @Test
    void userAuthorityReqScopesBySecurityCodeWithoutDuplicateCondition() {
        UUID tenant = UUID.randomUUID();
        UserAuthorityReq req = new UserAuthorityReq();
        req.setSecurityCode(tenant);

        QueryFragment.Condition condition = QueryFragment.Condition.of(req.toCriteria());

        assertThat(condition.toSql()).containsOnlyOnce("tenant_code IN");
        assertThat(condition.toSql()).doesNotContain("tenant_code =");
        assertThat(condition).containsEntry("tenantCode0", tenant)
                .containsEntry("tenantCode1", DEFAULT_UUID_CODE);
    }

    @Test
    void explicitTenantCodeTakesPrecedenceOverSecurityCode() {
        UUID explicit = UUID.randomUUID();
        MenuReq req = new MenuReq();
        req.setSecurityCode(UUID.randomUUID());
        req.setTenantCode(explicit);

        QueryFragment.Condition condition = QueryFragment.Condition.of(req.toCriteria());

        assertThat(condition).containsEntry("tenantCode0", explicit);
    }

    @Test
    void groupMemberToParamSqlScopesBySecurityCode() {
        UUID tenant = UUID.randomUUID();
        GroupMemberReq req = new GroupMemberReq();
        req.setSecurityCode(tenant);

        QueryFragment fragment = req.toParamSql();

        assertThat(fragment.querySql()).contains("a.tenant_code = :a_tenantCode");
        assertThat(fragment).containsEntry("a_tenantCode", tenant);
    }

    @Test
    void tenantMemberToParamSqlScopesBySecurityCode() {
        UUID tenant = UUID.randomUUID();
        TenantMemberReq req = new TenantMemberReq();
        req.setSecurityCode(tenant);

        QueryFragment fragment = req.toParamSql();

        assertThat(fragment.querySql()).contains("a.tenant_code = :a_tenantCode");
        assertThat(fragment).containsEntry("a_tenantCode", tenant);
    }

    @Test
    void administratorWithoutScopeSpansAllTenants() {
        Criteria criteria = new DictionaryReq().toCriteria();

        assertThat(QueryFragment.Condition.of(criteria).toSql()).doesNotContain("tenant_code");
    }
}
