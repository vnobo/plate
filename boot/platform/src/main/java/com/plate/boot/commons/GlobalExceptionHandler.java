package com.plate.boot.commons;

import com.plate.boot.commons.exception.RestServerException;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.AuthenticationException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.reactive.result.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;

import java.util.Optional;

/**
 * Centralized, reactive exception handler that translates exceptions thrown by REST endpoints
 * into a consistent {@link org.springframework.http.ProblemDetail} response body.
 * <p>
 * Handled exception types:
 * <ul>
 *   <li>Binding/validation failures ({@link WebExchangeBindException}, via {@link ResponseEntityExceptionHandler}).</li>
 *   <li>Malformed request input ({@code ServerWebInputException}).</li>
 *   <li>Authentication failures ({@link AuthenticationException}), mapped to {@code 401 Unauthorized}.</li>
 *   <li>Data access failures ({@link DataAccessException}).</li>
 *   <li>Any other uncaught {@link RuntimeException}.</li>
 * </ul>
 * Each handler returns a {@link ResponseEntity} whose body is a {@link ProblemDetail} carrying the
 * request URI, an error title, and the underlying message.
 */
@Log4j2
@ControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    /**
     * Handles {@link DataAccessException} by building a standardized {@link ProblemDetail} error response.
     *
     * @param ex       the {@link DataAccessException} that was thrown
     * @param exchange the current server web exchange, used to extract the request URI
     * @return a {@link Mono} with a {@link ResponseEntity} whose body is a {@link ProblemDetail}
     * describing the error (status {@link HttpStatus#INTERNAL_SERVER_ERROR})
     */
    @ExceptionHandler(DataAccessException.class)
    public Mono<ResponseEntity<Object>> handleDataAccessException(DataAccessException ex, ServerWebExchange exchange) {
        log.error(ex.getLocalizedMessage(), ex);
        String detail = Optional.ofNullable(ex.getCause())
                .map(Throwable::getLocalizedMessage)
                .orElseGet(ex::getLocalizedMessage);
        ProblemDetail problemDetail = ProblemDetail
                .forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, detail);
        problemDetail.setTitle("Bad Sql Grammar Data Access Exception");
        problemDetail.setType(exchange.getRequest().getURI());
        return handleExceptionInternal(ex, problemDetail, HttpHeaders.EMPTY,
                HttpStatus.INTERNAL_SERVER_ERROR, exchange);
    }

    @ExceptionHandler(AuthenticationException.class)
    public Mono<ResponseEntity<Object>> handleAuthenticationException(AuthenticationException ex,
                                                                     ServerWebExchange exchange) {
        log.debug("Authentication failed: {}", ex.getMessage());
        ProblemDetail problemDetail = ProblemDetail
                .forStatusAndDetail(HttpStatus.UNAUTHORIZED, ex.getMessage());
        problemDetail.setTitle("Authentication Failed");
        problemDetail.setType(exchange.getRequest().getURI());
        return handleExceptionInternal(ex, problemDetail, HttpHeaders.EMPTY,
                HttpStatus.UNAUTHORIZED, exchange);
    }

    /**
     * Handles {@link RestServerException}: renders the status and problem detail carried by the
     * exception instead of letting the generic runtime handler turn every domain failure into 500.
     *
     * @param ex       the domain exception
     * @param exchange the current server web exchange, used to extract the request URI
     * @return a {@link Mono} with a {@link ResponseEntity} whose body is the exception's {@link ProblemDetail}
     */
    @ExceptionHandler(RestServerException.class)
    public Mono<ResponseEntity<Object>> handleRestServerException(RestServerException ex, ServerWebExchange exchange) {
        HttpStatusCode status = ex.getStatusCode();
        if (status.is5xxServerError()) {
            log.error("Request failed with status {}: {}", status.value(), ex.getMessage(), ex);
        } else {
            log.debug("Request failed with status {}: {}", status.value(), ex.getMessage());
        }
        ProblemDetail problemDetail = ex.getBody();
        problemDetail.setType(exchange.getRequest().getURI());
        return handleExceptionInternal(ex, problemDetail, HttpHeaders.EMPTY, status, exchange);
    }

    /**
     * Handles any uncaught {@link RuntimeException} by building a standardized {@link ProblemDetail} error response.
     *
     * @param ex       the {@link RuntimeException} that was thrown
     * @param exchange the current server web exchange, used to extract the request URI
     * @return a {@link Mono} with a {@link ResponseEntity} whose body is a {@link ProblemDetail}
     * describing the error (status {@link HttpStatus#INTERNAL_SERVER_ERROR})
     */
    @ExceptionHandler(RuntimeException.class)
    public Mono<ResponseEntity<Object>> handleRuntimeException(RuntimeException ex, ServerWebExchange exchange) {
        log.error(ex.getMessage(), ex);
        ProblemDetail problemDetail = ProblemDetail
                .forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, ex.getLocalizedMessage());
        problemDetail.setTitle("Runtime Server Error Exception");
        problemDetail.setType(exchange.getRequest().getURI());
        return handleExceptionInternal(ex, problemDetail, HttpHeaders.EMPTY,
                HttpStatus.INTERNAL_SERVER_ERROR, exchange);
    }

    /**
     * Customize the handling of {@link WebExchangeBindException}.
     * <p>This method delegates to {@link #handleExceptionInternal}.
     *
     * @param ex       the exception to handle
     * @param headers  the headers to use for the response
     * @param status   the status code to use for the response
     * @param exchange the current request and response
     * @return a {@code Mono} with the {@code ResponseEntity} for the response
     */
    @Override
    protected Mono<ResponseEntity<Object>> handleWebExchangeBindException(WebExchangeBindException ex,
                                                                          HttpHeaders headers,
                                                                          HttpStatusCode status,
                                                                          ServerWebExchange exchange) {
        for (var err : ex.getAllErrors()) {
            log.error("Bind request error! Field: %s, error: %s"
                    .formatted(err.getObjectName(), err.getDefaultMessage()));
        }
        log.error(ex.getMessage(), ex);
        var errMsg = ex.getAllErrors().stream()
                .map(DefaultMessageSourceResolvable::getDefaultMessage).toList();
        ProblemDetail problemDetail = ProblemDetail
                .forStatusAndDetail(HttpStatus.BAD_REQUEST, StringUtils.collectionToCommaDelimitedString(errMsg));
        problemDetail.setTitle("Bad Request Bind Params Error");
        problemDetail.setType(exchange.getRequest().getURI());
        return handleExceptionInternal(ex, problemDetail, headers, status, exchange);
    }

    /**
     * Handles {@link ServerWebInputException} (malformed request input) by building a
     * standardized {@link ProblemDetail} error response.
     *
     * @param ex       the {@link ServerWebInputException} that was thrown
     * @param headers  the headers to use for the response
     * @param status   the status code to use for the response
     * @param exchange the current server web exchange, used to extract the request URI
     * @return a {@link Mono} with a {@link ResponseEntity} whose body is a {@link ProblemDetail}
     * describing the malformed-input error (status {@link HttpStatus#BAD_REQUEST})
     */
    @Override
    protected Mono<ResponseEntity<Object>> handleServerWebInputException(
            ServerWebInputException ex, HttpHeaders headers, HttpStatusCode status,
            ServerWebExchange exchange) {

        Throwable cause = ex.getCause();
        log.error(cause != null ? cause.getMessage() : ex.getMessage(), ex);
        String detail = Optional.ofNullable(ex.getCause())
                .map(Throwable::getLocalizedMessage)
                .orElseGet(ex::getLocalizedMessage);
        ProblemDetail problemDetail = ProblemDetail
                .forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problemDetail.setTitle("Bad Request Server Input Error");
        problemDetail.setType(exchange.getRequest().getURI());
        return handleExceptionInternal(ex, problemDetail, headers, status, exchange);
    }
}