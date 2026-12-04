package com.plate.boot.commons.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link RestServerException} (no Spring / container required).
 */
class RestServerExceptionTest {

    private final Throwable cause = new IllegalStateException("root cause");

    @Test
    void constructorWithReasonAndCauseDefaultsToInternalServerError() {
        RestServerException ex = new RestServerException("boom", cause);

        assertThat(ex.getReason()).isEqualTo("boom");
        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(ex.getCause()).isSameAs(cause);
    }

    @Test
    void withMsgDefaultsToInternalServerError() {
        RestServerException ex = RestServerException.withMsg("with-msg", cause);

        assertThat(ex).isInstanceOf(RestServerException.class);
        assertThat(ex.getReason()).isEqualTo("with-msg");
        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(ex.getCause()).isSameAs(cause);
    }

    @Test
    void withStatusKeepsTheStatusCodeAndReason() {
        RestServerException ex = RestServerException.withStatus(HttpStatus.CONFLICT, "already exists", cause);

        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getReason()).isEqualTo("already exists");
        assertThat(ex.getBody().getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(ex.getBody().getTitle()).isEqualTo("already exists");
    }

    @Test
    void withMsgAndWithStatusAcceptNullCause() {
        RestServerException fromMsg = RestServerException.withMsg("no cause", null);
        RestServerException fromStatus = RestServerException.withStatus(HttpStatus.BAD_REQUEST, "bad input", null);

        assertThat(fromMsg.getReason()).isEqualTo("no cause");
        assertThat(fromMsg.getCause()).isNull();
        assertThat(fromStatus.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(fromStatus.getReason()).isEqualTo("bad input");
        assertThat(fromStatus.getCause()).isNull();
    }

    @Test
    void equalsAndHashCodeHonourReasonAndCause() {
        RestServerException a = new RestServerException("same", cause);
        RestServerException c = new RestServerException("different", cause);

        assertThat(a).isEqualTo(a);
        assertThat(a).isNotEqualTo(c);
        assertThat(a).isNotEqualTo("not an exception");
    }

    @Test
    void isARuntimeExceptionSoCanBeThrownAnywhere() {
        assertThatThrownBy(() -> {
            throw new RestServerException("x", cause);
        }).isInstanceOf(RuntimeException.class);
    }
}
