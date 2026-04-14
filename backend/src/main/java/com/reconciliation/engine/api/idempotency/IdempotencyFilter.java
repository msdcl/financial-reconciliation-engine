package com.reconciliation.engine.api.idempotency;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Servlet filter that enforces Idempotency-Key semantics on POST/PUT requests.
 *
 * <p>First request with a given key: execute normally, cache {status, body}.
 * Subsequent requests with the same key within TTL: return the cached response
 * without re-invoking the controller.
 *
 * <p>Absence of the header is allowed — the request just runs unguarded.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class IdempotencyFilter extends OncePerRequestFilter {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";
    private static final Duration TTL = Duration.ofHours(24);
    private static final Logger log = LoggerFactory.getLogger(IdempotencyFilter.class);

    private final IdempotencyRepository repository;

    public IdempotencyFilter(IdempotencyRepository repository) {
        this.repository = repository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String method = request.getMethod();
        if (!"POST".equalsIgnoreCase(method) && !"PUT".equalsIgnoreCase(method)) {
            chain.doFilter(request, response);
            return;
        }
        String key = request.getHeader(HEADER);
        if (key == null || key.isBlank()) {
            chain.doFilter(request, response);
            return;
        }

        Optional<IdempotencyRecord> cached = repository.find(key);
        if (cached.isPresent()) {
            log.debug("Idempotency cache hit for key={} method={} path={}",
                    key, method, request.getRequestURI());
            IdempotencyRecord record = cached.get();
            response.setStatus(record.responseStatus());
            response.setContentType("application/json");
            response.setHeader(REPLAYED_HEADER, "true");
            byte[] body = record.responseBody().getBytes(StandardCharsets.UTF_8);
            response.setContentLength(body.length);
            response.getOutputStream().write(body);
            response.getOutputStream().flush();
            return;
        }

        ContentCachingResponseWrapper wrapper = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(request, wrapper);
        } finally {
            byte[] captured = wrapper.getContentAsByteArray();
            int status = wrapper.getStatus();
            wrapper.copyBodyToResponse();
            if (status < 400) {
                String body = new String(captured, StandardCharsets.UTF_8);
                if (body.isBlank()) body = "{}";
                repository.save(key, method, request.getRequestURI(), status, body,
                        Instant.now().plus(TTL));
            }
        }
    }
}
