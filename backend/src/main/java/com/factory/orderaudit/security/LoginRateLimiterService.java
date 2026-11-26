package com.factory.orderaudit.security;

import com.factory.orderaudit.config.AppProperties;
import com.factory.orderaudit.exception.RateLimitExceededException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory temporary login throttling keyed by client IP and login identifier.
 * Caps consecutive failed login attempts within a sliding window and enforces a
 * temporary cooldown instead of a permanent account lockout.
 */
@Service
@RequiredArgsConstructor
public class LoginRateLimiterService {

    private final AppProperties appProperties;
    private final Map<String, AttemptState> attempts = new ConcurrentHashMap<>();

    public void checkAllowed(String clientIp, String identifier) {
        AppProperties.LoginRateLimit cfg = appProperties.getLoginRateLimit();
        if (!cfg.isEnabled()) {
            return;
        }
        String key = buildKey(clientIp, identifier);
        AttemptState state = attempts.get(key);
        if (state == null) {
            return;
        }
        Instant now = Instant.now();
        synchronized (state) {
            if (state.blockedUntil != null && now.isBefore(state.blockedUntil)) {
                long remaining = Math.max(1L, state.blockedUntil.getEpochSecond() - now.getEpochSecond());
                throw new RateLimitExceededException(
                        "Too many failed login attempts. Please wait " + remaining + " seconds before trying again.",
                        remaining
                );
            }
            if (state.blockedUntil != null && !now.isBefore(state.blockedUntil)) {
                attempts.remove(key, state);
            }
        }
    }

    public void recordFailure(String clientIp, String identifier) {
        AppProperties.LoginRateLimit cfg = appProperties.getLoginRateLimit();
        if (!cfg.isEnabled()) {
            return;
        }
        String key = buildKey(clientIp, identifier);
        Instant now = Instant.now();
        AttemptState state = attempts.computeIfAbsent(key, k -> new AttemptState(now));
        synchronized (state) {
            if (now.isAfter(state.windowStart.plusSeconds(cfg.getWindowSeconds()))) {
                state.windowStart = now;
                state.failureCount = 0;
                state.blockedUntil = null;
            }
            state.failureCount++;
            if (state.failureCount >= cfg.getMaxAttempts()) {
                state.blockedUntil = now.plusSeconds(cfg.getCooldownSeconds());
            }
        }
    }

    public void recordSuccess(String clientIp, String identifier) {
        attempts.remove(buildKey(clientIp, identifier));
    }

    private String buildKey(String clientIp, String identifier) {
        String ip = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        String id = (identifier == null || identifier.isBlank()) ? "unknown" : identifier.trim().toLowerCase();
        return ip + "|" + id;
    }

    private static final class AttemptState {
        private Instant windowStart;
        private int failureCount;
        private Instant blockedUntil;

        private AttemptState(Instant windowStart) {
            this.windowStart = windowStart;
        }
    }
}
