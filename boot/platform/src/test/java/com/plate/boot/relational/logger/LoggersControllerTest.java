package com.plate.boot.relational.logger;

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
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link LoggersController}.
 */
@ExtendWith(MockitoExtension.class)
class LoggersControllerTest {

    @Mock
    private LoggersService loggersService;

    @InjectMocks
    private LoggersController controller;

    @Test
    void pageDelegatesAndWrapsInPagedModel() {
        LoggerReq request = new LoggerReq();
        Pageable pageable = PageRequest.of(0, 20);

        LoggerRes res = new LoggerRes();
        res.setPrefix("SEC");
        Page<LoggerRes> page = new PageImpl<>(List.of(res), pageable, 1);
        when(loggersService.page(request, pageable)).thenReturn(Mono.just(page));

        StepVerifier.create(controller.page(request, pageable))
                .assertNext(paged -> {
                    assertThat(paged).isInstanceOf(PagedModel.class);
                    assertThat(paged.getContent()).containsExactly(res);
                })
                .verifyComplete();

        verify(loggersService).page(request, pageable);
    }
}
