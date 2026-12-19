package dev.npcmemory.plugin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimiterTest {

    @Test
    void allowsUpToLimitInsideWindow() {
        RateLimiter limiter = new RateLimiter(2, 60_000L);
        assertTrue(limiter.allow("p1", 1_000L));
        assertTrue(limiter.allow("p1", 2_000L));
        assertFalse(limiter.allow("p1", 3_000L));
        assertTrue(limiter.allow("p2", 3_000L));
    }

    @Test
    void freesSlotsOnceWindowPasses() {
        RateLimiter limiter = new RateLimiter(1, 60_000L);
        assertTrue(limiter.allow("p1", 0L));
        assertFalse(limiter.allow("p1", 59_999L));
        assertTrue(limiter.allow("p1", 60_000L));
        assertFalse(limiter.allow("p1", 60_001L));
    }

    @Test
    void staysBoundedAndSweepsExpiredKeys() {
        RateLimiter limiter = new RateLimiter(2, 60_000L, 3);
        for (int i = 0; i < 3; i++) {
            assertTrue(limiter.allow("k" + i, 1_000L));
        }
        assertEquals(3, limiter.size());
        // All buckets still active: the oldest key is evicted, table stays bounded.
        assertTrue(limiter.allow("new", 2_000L));
        assertEquals(3, limiter.size());
        // Once old buckets expire, a fresh key sweeps them instead of evicting active ones.
        RateLimiter sweep = new RateLimiter(2, 60_000L, 3);
        for (int i = 0; i < 3; i++) {
            assertTrue(sweep.allow("old" + i, 0L));
        }
        assertTrue(sweep.allow("fresh", 100_000L));
        assertEquals(1, sweep.size());
    }
}
