package com.plate.boot.security.core.group;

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
 * Unit tests for {@link GroupsController}.
 */
@ExtendWith(MockitoExtension.class)
class GroupsControllerTest {

    @Mock
    private GroupsService groupsService;

    @InjectMocks
    private GroupsController controller;

    private static Group group(String name) {
        Group group = new Group();
        group.setName(name);
        return group;
    }

    @Test
    void searchDelegatesToService() {
        GroupReq request = new GroupReq();
        Pageable pageable = PageRequest.of(0, 20);
        Group group = group("ops");

        when(groupsService.search(request, pageable)).thenReturn(Flux.just(group));

        StepVerifier.create(controller.search(request, pageable))
                .expectNext(group)
                .verifyComplete();

        verify(groupsService).search(request, pageable);
    }

    @Test
    void pageDelegatesAndWrapsInPagedModel() {
        GroupReq request = new GroupReq();
        Pageable pageable = PageRequest.of(0, 20);
        Group group = group("ops");
        Page<Group> page = new PageImpl<>(List.of(group), pageable, 1);

        when(groupsService.page(request, pageable)).thenReturn(Mono.just(page));

        StepVerifier.create(controller.page(request, pageable))
                .assertNext(paged -> {
                    assertThat(paged).isInstanceOf(PagedModel.class);
                    assertThat(paged.getContent()).containsExactly(group);
                })
                .verifyComplete();

        verify(groupsService).page(request, pageable);
    }

    @Test
    void addDelegatesToService() {
        GroupReq request = new GroupReq();
        request.setName("ops");

        Group saved = group("ops");
        when(groupsService.operate(request)).thenReturn(Mono.just(saved));

        StepVerifier.create(controller.add(request))
                .expectNext(saved)
                .verifyComplete();

        verify(groupsService).operate(request);
    }

    @Test
    void deleteRejectsNullId() {
        GroupReq request = new GroupReq();

        assertThatThrownBy(() -> controller.delete(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ID must not be null");

        verify(groupsService, never()).delete(any(GroupReq.class));
    }

    @Test
    void deleteDelegatesWhenIdPresent() {
        GroupReq request = new GroupReq();
        request.setId(1);

        when(groupsService.delete(request)).thenReturn(Mono.empty());

        StepVerifier.create(controller.delete(request)).verifyComplete();

        verify(groupsService).delete(request);
    }
}
