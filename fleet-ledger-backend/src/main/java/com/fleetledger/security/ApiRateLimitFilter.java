package com.fleetledger.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class ApiRateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_SECONDS = 60L;
    private static final int AUTH_LIMIT_PER_MINUTE = 20;
    private static final int WEBHOOK_LIMIT_PER_MINUTE = 120;
    private static final int MAX_BUCKETS = 10_000;

    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, WindowCounter> buckets = new ConcurrentHashMap<>();
    private final AtomicLong lastCleanupEpoch = new AtomicLong(0L);

    @Value("${app.security.trust-forwarded-for:false}")
    private boolean trustForwardedFor;

    public ApiRateLimitFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = requestPath(request);
        return !(path.startsWith("/api/auth/") || path.startsWith("/api/webhooks/"));
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = requestPath(request);
        boolean isWebhook = path.startsWith("/api/webhooks/");
        int limit = isWebhook ? WEBHOOK_LIMIT_PER_MINUTE : AUTH_LIMIT_PER_MINUTE;

        long nowEpoch = Instant.now().getEpochSecond();
        long window = nowEpoch / WINDOW_SECONDS;
        long retryAfter = Math.max(1L, WINDOW_SECONDS - (nowEpoch % WINDOW_SECONDS));

        String clientIp = extractClientIp(request);
        String key = (isWebhook ? "wh:" : "auth:") + clientIp + ":" + window;

        WindowCounter counter = buckets.computeIfAbsent(key, k -> new WindowCounter(window));
        if (counter.count.incrementAndGet() > limit) {
            if (!response.isCommitted()) {
                response.setStatus(429);
                response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfter));
                response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                objectMapper.writeValue(response.getWriter(), Map.of("error", "Too many requests"));
            }
            return;
        }

        evictExpiredBuckets(window);
        filterChain.doFilter(request, response);
    }

    private String requestPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return "";
        }
        String ctx = request.getContextPath();
        if (ctx != null && !ctx.isEmpty() && uri.startsWith(ctx)) {
            return uri.substring(ctx.length());
        }
        return uri;
    }

    private String extractClientIp(HttpServletRequest request) {
        String rawIp = null;
        if (trustForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                rawIp = forwarded.split(",")[0].trim();
            }
        }
        if (rawIp == null || rawIp.isEmpty()) {
            rawIp = request.getRemoteAddr();
        }
        if (rawIp == null || rawIp.isBlank()) {
            return "unknown";
        }
        String sanitized = rawIp.replaceAll("[\\r\\n\\x00]", "").trim();
        return sanitized.isEmpty() ? "unknown" : sanitized;
    }

    private void evictExpiredBuckets(long currentWindow) {
        if (buckets.size() <= MAX_BUCKETS) {
            return;
        }
        long prev = lastCleanupEpoch.get();
        if (currentWindow > prev && lastCleanupEpoch.compareAndSet(prev, currentWindow)) {
            buckets.entrySet().removeIf(e -> e.getValue().window < currentWindow - 1);
        }
    }

    private record WindowCounter(long window, AtomicInteger count) {
        WindowCounter(long window) {
            this(window, new AtomicInteger(0));
        }
    }
}