package com.plate.boot.security;

import com.plate.boot.commons.base.AuthenticatedUser;
import com.plate.boot.commons.exception.RestServerException;
import com.plate.boot.commons.utils.ContextUtils;
import com.plate.boot.commons.utils.DatabaseUtils;
import com.plate.boot.relational.dictionaries.DictionariesRepository;
import com.plate.boot.relational.dictionaries.DictionariesService;
import com.plate.boot.relational.dictionaries.Dictionary;
import com.plate.boot.relational.dictionaries.DictionaryReq;
import com.plate.boot.relational.menus.Menu;
import com.plate.boot.relational.menus.MenuReq;
import com.plate.boot.relational.menus.MenusRepository;
import com.plate.boot.relational.menus.MenusService;
import com.plate.boot.security.core.group.Group;
import com.plate.boot.security.core.group.GroupReq;
import com.plate.boot.security.core.group.GroupsRepository;
import com.plate.boot.security.core.group.GroupsService;
import com.plate.boot.security.core.group.authority.GroupAuthoritiesRepository;
import com.plate.boot.security.core.group.authority.GroupAuthoritiesService;
import com.plate.boot.security.core.group.authority.GroupAuthority;
import com.plate.boot.security.core.group.authority.GroupAuthorityReq;
import com.plate.boot.security.core.group.member.GroupMember;
import com.plate.boot.security.core.group.member.GroupMemberReq;
import com.plate.boot.security.core.group.member.GroupMembersRepository;
import com.plate.boot.security.core.group.member.GroupMembersService;
import com.plate.boot.security.core.tenant.member.TenantMember;
import com.plate.boot.security.core.tenant.member.TenantMemberReq;
import com.plate.boot.security.core.tenant.member.TenantMembersRepository;
import com.plate.boot.security.core.tenant.member.TenantMembersService;
import com.plate.boot.security.core.user.User;
import com.plate.boot.security.core.user.UserReq;
import com.plate.boot.security.core.user.UsersRepository;
import com.plate.boot.security.core.user.UsersService;
import com.plate.boot.security.core.user.authority.UserAuthoritiesRepository;
import com.plate.boot.security.core.user.authority.UserAuthoritiesService;
import com.plate.boot.security.core.user.authority.UserAuthority;
import com.plate.boot.security.core.user.authority.UserAuthorityReq;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.r2dbc.core.ReactiveUpdateOperation;
import org.springframework.data.relational.core.query.Query;
import org.springframework.data.relational.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static com.plate.boot.commons.utils.ContextUtils.RULE_ADMINISTRATORS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies tenant isolation on {@code @RequestBody} write and delete paths (no database required).
 * Non-system-administrators must only mutate rows owned by their current tenant; shared default
 * rows and other tenants' rows are not writable, even when the client supplies their code or id.
 */
class TenantWriteIsolationTest {

    private final UUID tenantA = UUID.randomUUID();
    private final UUID tenantB = UUID.randomUUID();

    private ApplicationEventPublisher publisher;
    private static tools.jackson.databind.json.JsonMapper previousMapper;

    @org.junit.jupiter.api.BeforeAll
    static void setUpMapper() {
        previousMapper = ContextUtils.OBJECT_MAPPER;
        ContextUtils.OBJECT_MAPPER = tools.jackson.databind.json.JsonMapper.builder().build();
    }

    @org.junit.jupiter.api.AfterAll
    static void tearDownMapper() {
        ContextUtils.OBJECT_MAPPER = previousMapper;
    }

    @BeforeEach
    void setUp() {
        publisher = mock(ApplicationEventPublisher.class);
        ContextUtils.APPLICATION_EVENT_PUBLISHER = publisher;
    }

    @AfterEach
    void tearDown() {
        ContextUtils.APPLICATION_EVENT_PUBLISHER = null;
    }

    @Test
    void menuModifyAndDeleteExcludeOtherTenantAndSharedDefaultRows() {
        MenusRepository repository = mock(MenusRepository.class);
        MenusService service = new MenusService(repository);
        UUID code = UUID.randomUUID();

        MenuReq request = MenuReq.of(tenantB, "ROLE_X");
        request.setCode(code);

        when(repository.findByCodeAndTenantCode(code, tenantA)).thenReturn(Mono.empty());

        StepVerifier.create(asTenant(service.modify(request), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.NOT_FOUND))
                .verify();
        StepVerifier.create(asTenant(service.delete(request), tenantA, false)).verifyComplete();

        verify(repository, never()).findByCode(any());
        verify(repository, never()).save(any(Menu.class));
        verify(repository, never()).delete(any(Menu.class));
        org.mockito.Mockito.verifyNoInteractions(publisher);
    }

    @Test
    void menuAddRejectsSpoofedTenantAndStampsCallerTenant() {
        MenusRepository repository = mock(MenusRepository.class);
        MenusService service = new MenusService(repository);

        MenuReq spoofed = MenuReq.of(tenantB, "ROLE_SPOOF");
        StepVerifier.create(asTenant(service.add(spoofed), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.FORBIDDEN))
                .verify();

        MenuReq clean = MenuReq.of(null, "ROLE_OWN");
        clean.setTenantCode(null);
        when(repository.findByTenantCodeAndAuthority(tenantA, "ROLE_OWN")).thenReturn(Mono.empty());
        when(repository.findByCodeAndTenantCode(any(), eq(tenantA))).thenReturn(Mono.empty());
        when(repository.save(any(Menu.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));

        StepVerifier.create(asTenant(service.add(clean), tenantA, false))
                .assertNext(menu -> assertThat(menu.getTenantCode()).isEqualTo(tenantA))
                .verifyComplete();
        verify(repository, never()).save(argThatTenant(tenantB));
    }

    @Test
    void dictionaryModifyDeleteAndAddAreTenantScoped() {
        DictionariesRepository repository = mock(DictionariesRepository.class);
        DictionariesService service = new DictionariesService(repository);
        UUID code = UUID.randomUUID();

        DictionaryReq modify = new DictionaryReq();
        modify.setCode(code);
        modify.setDictType("STATUS");
        modify.setDictKey("A");
        when(repository.findByCodeAndTenantCode(code, tenantA)).thenReturn(Mono.empty());

        StepVerifier.create(asTenant(service.modify(modify), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.NOT_FOUND))
                .verify();
        StepVerifier.create(asTenant(service.delete(modify), tenantA, false)).verifyComplete();
        verify(repository, never()).findByCode(any());
        verify(repository, never()).delete(any(Dictionary.class));

        DictionaryReq add = new DictionaryReq();
        add.setDictType("STATUS");
        add.setDictKey("OWN");
        add.setDictValue("1");
        when(repository.findByTenantCodeAndDictTypeAndDictKey(tenantA, "STATUS", "OWN")).thenReturn(Mono.empty());
        when(repository.findByCodeAndTenantCode(any(), eq(tenantA))).thenReturn(Mono.empty());
        when(repository.save(any(Dictionary.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));

        StepVerifier.create(asTenant(service.add(add), tenantA, false))
                .assertNext(dict -> assertThat(dict.getTenantCode()).isEqualTo(tenantA))
                .verifyComplete();
    }

    @Test
    void userModifyAndDeleteUseTenantScopedLookups() {
        UsersRepository repository = mock(UsersRepository.class);
        UsersService service = new UsersService(mock(PasswordEncoder.class), repository);

        UserReq modify = new UserReq();
        modify.setUsername("bob");
        when(repository.findByUsernameAndTenantCode("bob", tenantA)).thenReturn(Mono.empty());

        StepVerifier.create(asTenant(service.modify(modify), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.NOT_FOUND))
                .verify();

        UUID code = UUID.randomUUID();
        UserReq delete = new UserReq();
        delete.setCode(code);
        when(repository.findByCodeAndTenantCode(code, tenantA)).thenReturn(Mono.empty());
        StepVerifier.create(asTenant(service.delete(delete), tenantA, false)).verifyComplete();

        verify(repository, never()).findByUsername(any());
        verify(repository, never()).findByCode(any());
        verify(repository, never()).delete(any(User.class));
    }

    @Test
    void groupOperateDeleteAndAdminOverrideBehaveAsExpected() {
        GroupsRepository repository = mock(GroupsRepository.class);
        GroupsService service = new GroupsService(repository);

        GroupReq crossAdd = new GroupReq();
        crossAdd.setCode(UUID.randomUUID());
        crossAdd.setTenantCode(tenantB);
        StepVerifier.create(asTenant(service.operate(crossAdd), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.FORBIDDEN))
                .verify();

        GroupReq delete = new GroupReq();
        delete.setCode(UUID.randomUUID());
        when(repository.findByCodeAndTenantCode(delete.getCode(), tenantA)).thenReturn(Mono.empty());
        StepVerifier.create(asTenant(service.delete(delete), tenantA, false)).verifyComplete();
        verify(repository, never()).findByCode(any());
        verify(repository, never()).delete(any(Group.class));
    }

    @Test
    void systemAdminCanModifyAnotherTenantMenuWithoutChangingItsTenant() {
        MenusRepository repository = mock(MenusRepository.class);
        MenusService service = new MenusService(repository);
        UUID code = UUID.randomUUID();

        Menu existing = new Menu();
        existing.setId(3);
        existing.setCode(code);
        existing.setTenantCode(tenantB);
        existing.setAuthority("ROLE_B");

        Menu old = new Menu();
        old.setId(3);
        old.setCode(code);
        old.setTenantCode(tenantB);

        MenuReq request = MenuReq.of(null, "ignored");
        request.setTenantCode(null);
        request.setCode(code);
        request.setName("updated");

        when(repository.findByCode(code)).thenReturn(Mono.just(existing));
        when(repository.findByTenantCodeAndAuthority(any(), any())).thenReturn(Mono.empty());
        when(repository.findById(3)).thenReturn(Mono.just(old));
        when(repository.save(any(Menu.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));

        StepVerifier.create(asTenant(service.modify(request), tenantA, true))
                .assertNext(menu -> {
                    assertThat(menu.getTenantCode()).isEqualTo(tenantB);
                    assertThat(menu.getName()).isEqualTo("updated");
                })
                .verifyComplete();
    }

    @Test
    void userAuthorityWriteRequiresUserInSameTenantAndDeleteByTenantId() {
        UserAuthoritiesRepository repository = mock(UserAuthoritiesRepository.class);
        UsersRepository usersRepository = mock(UsersRepository.class);
        UserAuthoritiesService service = new UserAuthoritiesService(repository, usersRepository);

        UUID foreignUser = UUID.randomUUID();
        UserAuthorityReq foreign = new UserAuthorityReq();
        foreign.setUserCode(foreignUser);
        foreign.setAuthority("ROLE_USER");
        when(usersRepository.findByCodeAndTenantCode(foreignUser, tenantA)).thenReturn(Mono.empty());

        StepVerifier.create(asTenant(service.operate(foreign), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.FORBIDDEN))
                .verify();
        verify(repository, never()).save(any(UserAuthority.class));

        UserAuthorityReq delete = new UserAuthorityReq();
        delete.setId(42);
        when(repository.findByIdAndTenantCode(42, tenantA)).thenReturn(Mono.empty());
        StepVerifier.create(asTenant(service.delete(delete), tenantA, false)).verifyComplete();
        verify(repository, never()).findById(anyInt());
        verify(repository, never()).delete(any(UserAuthority.class));
    }

    @Test
    void tenantMemberWriteAndDeleteAreRestrictedToTenant() {
        TenantMembersRepository repository = mock(TenantMembersRepository.class);
        TenantMembersService service = new TenantMembersService(repository);

        TenantMemberReq spoofed = new TenantMemberReq();
        spoofed.setUserCode(UUID.randomUUID());
        spoofed.setTenantCode(tenantB);
        StepVerifier.create(asTenant(service.operate(spoofed), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.FORBIDDEN))
                .verify();

        R2dbcEntityTemplate template = mock(R2dbcEntityTemplate.class);
        ReactiveUpdateOperation.ReactiveUpdate update = mock(ReactiveUpdateOperation.ReactiveUpdate.class);
        ReactiveUpdateOperation.TerminatingUpdate terminate =
                mock(ReactiveUpdateOperation.TerminatingUpdate.class);
        when(template.update(TenantMember.class)).thenReturn(update);
        when(update.matching(any(Query.class))).thenReturn(terminate);
        when(terminate.apply(any(Update.class))).thenReturn(Mono.just(1L));
        when(template.selectOne(any(Query.class), eq(TenantMember.class))).thenReturn(Mono.empty());
        when(repository.save(any(TenantMember.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));

        R2dbcEntityTemplate previous = DatabaseUtils.ENTITY_TEMPLATE;
        DatabaseUtils.ENTITY_TEMPLATE = template;
        try {
            TenantMemberReq clean = new TenantMemberReq();
            clean.setUserCode(UUID.randomUUID());
            clean.setEnabled(true);

            StepVerifier.create(asTenant(service.operate(clean), tenantA, false))
                    .assertNext(member -> assertThat(member.getTenantCode()).isEqualTo(tenantA))
                    .verifyComplete();
        } finally {
            DatabaseUtils.ENTITY_TEMPLATE = previous;
        }

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        verify(update).matching(queryCaptor.capture());
        assertThat(queryCaptor.getValue().getCriteria()).isPresent();
        assertThat(queryCaptor.getValue().getCriteria().get().toString()).contains("tenantCode");

        TenantMember member = new TenantMember();
        member.setId(9L);
        member.setTenantCode(tenantA);
        TenantMemberReq delete = new TenantMemberReq();
        delete.setId(9L);
        when(repository.findByIdAndTenantCode(9L, tenantA)).thenReturn(Mono.just(member));
        when(repository.delete(member)).thenReturn(Mono.empty());

        StepVerifier.create(asTenant(service.delete(delete), tenantA, false)).verifyComplete();
        verify(repository).delete(member);
    }

    @Test
    void groupAuthorityAndGroupMemberWritesCheckOwningGroupTenant() {
        GroupAuthoritiesRepository authorityRepo = mock(GroupAuthoritiesRepository.class);
        GroupsRepository groupsRepo = mock(GroupsRepository.class);
        GroupAuthoritiesService authorityService = new GroupAuthoritiesService(authorityRepo, groupsRepo);

        UUID groupBCode = UUID.randomUUID();
        GroupAuthorityReq authorityReq = new GroupAuthorityReq();
        authorityReq.setGroupCode(groupBCode);
        authorityReq.setAuthority("ROLE_ADMIN");
        when(groupsRepo.findByCodeAndTenantCode(groupBCode, tenantA)).thenReturn(Mono.empty());

        StepVerifier.create(asTenant(authorityService.operate(authorityReq), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.FORBIDDEN))
                .verify();

        GroupAuthority row = new GroupAuthority();
        row.setId(7);
        row.setGroupCode(groupBCode);
        authorityReq.setId(7);
        when(authorityRepo.findById(7)).thenReturn(Mono.just(row));
        StepVerifier.create(asTenant(authorityService.delete(authorityReq), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.FORBIDDEN))
                .verify();
        verify(authorityRepo, never()).save(any(GroupAuthority.class));
        verify(authorityRepo, never()).delete(any(GroupAuthority.class));

        GroupMembersRepository memberRepo = mock(GroupMembersRepository.class);
        UsersRepository usersRepo = mock(UsersRepository.class);
        GroupMembersService memberService = new GroupMembersService(memberRepo, groupsRepo, usersRepo);

        UUID ownGroup = UUID.randomUUID();
        UUID foreignUser = UUID.randomUUID();
        Group group = new Group();
        group.setCode(ownGroup);
        group.setTenantCode(tenantA);
        when(groupsRepo.findByCodeAndTenantCode(ownGroup, tenantA)).thenReturn(Mono.just(group));
        when(usersRepo.findByCodeAndTenantCode(foreignUser, tenantA)).thenReturn(Mono.empty());

        GroupMemberReq memberReq = new GroupMemberReq();
        memberReq.setGroupCode(ownGroup);
        memberReq.setUserCode(foreignUser);
        StepVerifier.create(asTenant(memberService.operate(memberReq), tenantA, false))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.FORBIDDEN))
                .verify();
        verify(memberRepo, never()).save(any(GroupMember.class));
    }

    @Test
    void unauthenticatedInternalFlowRemainsUnscoped() {
        StepVerifier.create(com.plate.boot.commons.utils.TenantWriteScope.tenant())
                .assertNext(scope -> assertThat(scope).isEmpty())
                .verifyComplete();
    }

    private static <T> Mono<T> asTenant(Mono<T> publisher, UUID tenant, boolean admin) {
        AuthenticatedUser principal = mock(AuthenticatedUser.class);
        when(principal.getTenantCode()).thenReturn(tenant);
        when(principal.getCode()).thenReturn(UUID.randomUUID());
        when(principal.getName()).thenReturn("tester");

        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority(
                admin ? RULE_ADMINISTRATORS : "ROLE_USER"));
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(principal);
        org.mockito.Mockito.doReturn(authorities).when(authentication).getAuthorities();

        return publisher.contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication));
    }

    private static void assertStatus(Throwable error, HttpStatus status) {
        assertThat(error).isInstanceOf(RestServerException.class);
        assertThat(((RestServerException) error).getStatusCode()).isEqualTo(status);
    }

    private static Menu argThatTenant(UUID tenant) {
        return org.mockito.ArgumentMatchers.argThat(menu -> tenant.equals(menu.getTenantCode()));
    }
}
