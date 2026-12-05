package com.sky.agent.idem;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.sky.agent.chat.ChatData;
import com.sky.agent.config.AgentProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class IdempotencyStore {

    private final Cache<String, ChatData> cache;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    public IdempotencyStore(AgentProperties properties) {
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(Math.max(properties.getIdempotencyMinutes(), 1)))
                .maximumSize(2000)
                .build();
    }

    public LockHandle lock(String role, Long userId, String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return new LockHandle(new Object(), null);
        }
        String mapKey = key(role, userId, requestId);
        Object mutex = locks.computeIfAbsent(mapKey, ignored -> new Object());
        return new LockHandle(mutex, mapKey);
    }

    public Optional<ChatData> get(String role, Long userId, String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(cache.getIfPresent(key(role, userId, requestId)));
    }

    public void put(String role, Long userId, String requestId, ChatData data) {
        if (requestId == null || requestId.isBlank() || data == null) {
            return;
        }
        cache.put(key(role, userId, requestId), data);
    }

    int lockCount() {
        return locks.size();
    }

    static String key(String role, Long userId, String requestId) {
        return role + ":" + userId + ":" + requestId;
    }

    public final class LockHandle implements AutoCloseable {
        private final Object mutex;
        private final String mapKey;

        private LockHandle(Object mutex, String mapKey) {
            this.mutex = mutex;
            this.mapKey = mapKey;
        }

        public Object mutex() {
            return mutex;
        }

        @Override
        public void close() {
            if (mapKey != null) {
                locks.remove(mapKey, mutex);
            }
        }
    }
}
