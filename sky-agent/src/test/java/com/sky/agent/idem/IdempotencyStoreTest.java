package com.sky.agent.idem;

import com.sky.agent.config.AgentProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IdempotencyStoreTest {

    @Test
    void lockIsReleasedAfterClose() {
        AgentProperties properties = new AgentProperties();
        properties.setIdempotencyMinutes(5);
        IdempotencyStore store = new IdempotencyStore(properties);
        assertEquals(0, store.lockCount());
        for (int i = 0; i < 1000; i++) {
            try (IdempotencyStore.LockHandle handle = store.lock("ADMIN", 1L, "r" + i)) {
                synchronized (handle.mutex()) {
                    // hold then release
                }
            }
        }
        assertEquals(0, store.lockCount());
    }
}
