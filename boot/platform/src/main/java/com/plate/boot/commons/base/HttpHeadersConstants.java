package com.plate.boot.commons.base;

/**
 * Shared HTTP header constants used by both infrastructure and security modules.
 *
 * @author <a href="https://github.com/vnobo">Alex Bob</a>
 */
public final class HttpHeadersConstants {

    /** Header used by AJAX clients to declare the request type. */
    public static final String X_REQUESTED_WITH = "X-Requested-With";

    /** Value identifying an XMLHttpRequest. */
    public static final String XML_HTTP_REQUEST = "XMLHttpRequest";

    private HttpHeadersConstants() {
    }
}
