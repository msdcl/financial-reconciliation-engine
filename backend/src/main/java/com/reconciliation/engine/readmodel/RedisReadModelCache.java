package com.reconciliation.engine.readmodel;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Read-through cache for account balance views.
 * Falls back to PostgreSQL on any Redis failure — Redis is a cache, not source of truth.
 */
@Component
@ConditionalOnBean(StringRedisTemplate.class)
public class RedisReadModelCache {

    private static final Logger log = LoggerFactory.getLogger(RedisReadModelCache.class);
    private static final String KEY_PREFIX = "account:balance:";
    private static final Duration TTL = Duration.ofMinutes(10);

    private final StringRedisTemplate redisTemplate;
    private final AccountBalanceRepository accountBalanceRepository;
    private final ObjectMapper objectMapper;

    public RedisReadModelCache(StringRedisTemplate redisTemplate,
                               AccountBalanceRepository accountBalanceRepository,
                               ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.accountBalanceRepository = accountBalanceRepository;
        this.objectMapper = objectMapper;
    }

    public Optional<AccountBalanceView> getAccountBalance(String accountId) {
        String key = KEY_PREFIX + accountId;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                return Optional.of(objectMapper.readValue(cached, AccountBalanceView.class));
            }
        } catch (Exception e) {
            log.warn("Redis read failed for {}, falling back to PostgreSQL: {}", key, e.getMessage());
        }

        Optional<AccountBalanceView> view = accountBalanceRepository.findById(accountId);
        view.ifPresent(v -> {
            try {
                redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(v), TTL);
            } catch (Exception e) {
                log.warn("Redis write failed for {}: {}", key, e.getMessage());
            }
        });
        return view;
    }

    public void invalidate(String accountId) {
        try {
            redisTemplate.delete(KEY_PREFIX + accountId);
        } catch (Exception e) {
            log.warn("Redis delete failed for account {}: {}", accountId, e.getMessage());
        }
    }
}
