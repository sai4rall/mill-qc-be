package com.pafpl.qc.monitoring;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Every error the API answers with (4xx and 5xx), counted and logged in one place.
 * Prometheus: {@code qc_errors_total{status="409",outcome="CLIENT_ERROR",exception="ConflictException",method="PUT",uri="/api/rice-reports"}}.
 * {@code uri} is the matched route pattern (ids stay out of it), or UNKNOWN when the request was refused before routing
 * (sign-in and session checks); {@code exception} is the exception class or, for those, a short reason.
 */
@Component
public class ErrorMetrics {

    public static final String METRIC = "qc.errors";
    private static final Logger log = LoggerFactory.getLogger(ErrorMetrics.class);

    private final MeterRegistry registry;

    public ErrorMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /**
     * From the exception handler: the request is taken from the current thread. {@code message} is what the user is
     * told; the exception's own message is not logged for 4xx, because it can hold the rejected input (a password).
     * 5xx are logged with the whole exception.
     */
    public void record(int status, Throwable ex, String message) {
        if (ex instanceof org.springframework.dao.DataIntegrityViolationException dive) {
            message = message + " (" + dive.getMostSpecificCause().getMessage() + ")";
        }
        record(currentRequest(), status, ex.getClass().getSimpleName(), message, status >= 500 ? ex : null);
    }

    /** From a filter that answers by itself (no exception thrown). */
    public void record(HttpServletRequest request, int status, String reason, String message) {
        record(request, status, reason, message, null);
    }

    private void record(HttpServletRequest request, int status, String exception, String message, Throwable error) {
        String method = request == null ? "UNKNOWN" : request.getMethod();
        String uri = uriOf(request);
        Counter.builder(METRIC)
                .description("Errors answered by the API, by HTTP status and exception")
                .tag("status", String.valueOf(status))
                .tag("outcome", status >= 500 ? "SERVER_ERROR" : "CLIENT_ERROR")
                .tag("exception", exception)
                .tag("method", method)
                .tag("uri", uri)
                .register(registry)
                .increment();
        if (error != null) {
            log.error("{} {} -> {} {}", method, uri, status, exception, error);
        } else if (status == 401 || status == 404) {
            // Expired sessions and unknown URLs are everyday events.
            log.debug("{} {} -> {} {}: {}", method, uri, status, exception, message);
        } else {
            log.info("{} {} -> {} {}: {}", method, uri, status, exception, message);
        }
    }

    private static String uriOf(HttpServletRequest request) {
        Object pattern = request == null ? null : request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        return pattern == null ? "UNKNOWN" : pattern.toString();
    }

    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }
}
