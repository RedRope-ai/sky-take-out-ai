package com.sky.utils;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 用 StringRedisTemplate，避免 JDK 序列化后 Lua 比对失败。
 * 释放锁必须值相等才删，禁止裸 delete。
 */
@Component
public class RedisLockUtil {

    public static final String UNLOCK_SCRIPT =
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end";

    private static final DefaultRedisScript<Long> UNLOCK = new DefaultRedisScript<Long>();

    static {
        UNLOCK.setScriptText(UNLOCK_SCRIPT);
        UNLOCK.setResultType(Long.class);
    }

    private final StringRedisTemplate stringRedisTemplate;

    public RedisLockUtil(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public String tryLock(String key, long ttlMinutes) {
        String token = UUID.randomUUID().toString();
        Boolean ok = stringRedisTemplate.opsForValue().setIfAbsent(key, token, ttlMinutes, TimeUnit.MINUTES);
        if (Boolean.TRUE.equals(ok)) {
            return token;
        }
        return null;
    }

    public void unlock(String key, String token) {
        if (key == null || token == null) {
            return;
        }
        stringRedisTemplate.execute(UNLOCK, Collections.singletonList(key), token);
    }
}
