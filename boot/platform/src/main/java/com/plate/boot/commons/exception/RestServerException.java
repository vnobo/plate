package com.plate.boot.commons.exception;

import lombok.EqualsAndHashCode;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.server.ResponseStatusException;

/**
 * Represents a REST request failure with an explicit HTTP status, a reason and a cause.
 * <p>
 * Extends {@link ResponseStatusException} so the status travels with the exception. The
 * global exception handler turns it into an RFC 7807 {@code ProblemDetail}, and callers that
 * do not choose a status keep the historical {@code 500 Internal Server Error} default.
 *
 * @author Alex bob(<a href="https://github.com/vnobo">AlexBob</a>)
 */
@EqualsAndHashCode(callSuper = true)
public class RestServerException extends ResponseStatusException {

    /**
     * Creates an exception that defaults to {@code 500 Internal Server Error}.
     *
     * @param reason the detail message
     * @param cause  the cause
     */
    public RestServerException(String reason, @Nullable Throwable cause) {
        this(HttpStatus.INTERNAL_SERVER_ERROR, reason, cause);
    }

    /**
     * Creates an exception with an explicit status.
     *
     * @param status the HTTP status to return
     * @param reason the detail message
     * @param cause  the cause
     */
    public RestServerException(HttpStatusCode status, String reason, @Nullable Throwable cause) {
        super(status, reason, cause);
    }

    /**
     * Creates an exception that defaults to {@code 500 Internal Server Error}.
     *
     * @param reason the detail message
     * @param cause  the cause
     * @return a new instance of RestServerException
     */
    public static RestServerException withMsg(String reason, @Nullable Throwable cause) {
        return withStatus(HttpStatus.INTERNAL_SERVER_ERROR, reason, cause);
    }

    /**
     * Creates an exception with an explicit status, mirroring the reason and cause into the
     * problem detail and adopting the cause stack trace for the log output.
     *
     * @param status the HTTP status to return
     * @param reason the detail message
     * @param cause  the cause
     * @return a new instance of RestServerException
     */
    public static RestServerException withStatus(HttpStatusCode status, String reason, @Nullable Throwable cause) {
        var ex = new RestServerException(status, reason, cause);
        ex.setTitle(reason);
        if (cause != null) {
            ex.setDetail(cause.getMessage());
            ex.setStackTrace(cause.getStackTrace());
        }
        return ex;
    }

}
