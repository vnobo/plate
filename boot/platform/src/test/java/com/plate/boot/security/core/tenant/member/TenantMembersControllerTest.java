package com.plate.boot.security.core.tenant.member;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link TenantMembersController}.
 */
@ExtendWith(MockitoExtension.class)
class TenantMembersControllerTest {

    @Mock
    private TenantMembersService tenantMembersService;

    @InjectMocks
    private TenantMembersController controller;

    private static TenantMemberRes memberRes() {
        TenantMemberRes res = new TenantMemberRes();
        res.setName("acme");
        return res;
    }

    private static TenantMember member() {
        TenantMember member = new TenantMember();
        member.setUserCode(java.util.UUID.randomUUID());
        member.setEnabled(true);
        return member;
    }

    @Test
    void searchDelegatesToService() {
        TenantMemberReq request = new TenantMemberReq();
        Pageable pageable = PageRequest.of(0, 20);
        TenantMemberRes res = memberRes();

        when(tenantMembersService.search(request, pageable)).thenReturn(Flux.just(res));

        StepVerifier.create(controller.search(request, pageable))
                .expectNext(res)
                .verifyComplete();

        verify(tenantMembersService).search(request, pageable);
    }

    @Test
    void pageDelegatesAndWrapsInPagedModel() {
        TenantMemberReq request = new TenantMemberReq();
        Pageable pageable = PageRequest.of(0, 20);
        TenantMemberRes res = memberRes();
        Page<TenantMemberRes> page = new PageImpl<>(List.of(res), pageable, 1);

        when(tenantMembersService.page(request, pageable)).thenReturn(Mono.just(page));

        StepVerifier.create(controller.page(request, pageable))
                .assertNext(paged -> {
                    assertThat(paged).isInstanceOf(PagedModel.class);
                    assertThat(paged.getContent()).containsExactly(res);
                })
                .verifyComplete();

        verify(tenantMembersService).page(request, pageable);
    }

    @Test
    void saveDelegatesToService() {
        TenantMemberReq request = new TenantMemberReq();
        TenantMember member = member();
        when(tenantMembersService.operate(request)).thenReturn(Mono.just(member));

        StepVerifier.create(controller.save(request))
                .expectNext(member)
                .verifyComplete();

        verify(tenantMembersService).operate(request);
    }

    @Test
    void saveBatchEmitsProgressEvents() {
        TenantMemberReq first = new TenantMemberReq();
        TenantMemberReq second = new TenantMemberReq();
        when(tenantMembersService.operate(any(TenantMemberReq.class))).thenReturn(Mono.just(member()));

        StepVerifier.create(controller.saveBatch(Flux.just(first, second)))
                .assertNext(event -> assertThat(event.getProcessed()).isZero())
                .assertNext(event -> assertThat(event.getProcessed()).isEqualTo(1L))
                .assertNext(event -> assertThat(event.getProcessed()).isEqualTo(2L))
                .assertNext(event -> assertThat(event.getProcessed()).isEqualTo(100L))
                .verifyComplete();

        verify(tenantMembersService, times(2)).operate(any(TenantMemberReq.class));
    }

    @Test
    void deleteRejectsNullId() {
        TenantMemberReq request = new TenantMemberReq();

        assertThatThrownBy(() -> controller.delete(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ID must not be null");

        verify(tenantMembersService, never()).delete(any(TenantMemberReq.class));
    }

    @Test
    void deleteDelegatesWhenIdPresent() {
        TenantMemberReq request = new TenantMemberReq();
        request.setId(1L);

        when(tenantMembersService.delete(request)).thenReturn(Mono.empty());

        StepVerifier.create(controller.delete(request)).verifyComplete();

        verify(tenantMembersService).delete(request);
    }
}
