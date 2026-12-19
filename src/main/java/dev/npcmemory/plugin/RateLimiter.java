package dev.npcmemory.plugin;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Per-key sliding window rate limiter. Thread safe and bounded. */
public final class RateLimiter {

    private final int limit;
    private final long windowMillis;
    private final int maxKeys;
    private final Map<String, Deque<Long>> hits = new LinkedHashMap<>();

    public RateLimiter(int limit, long windowMillis) {
        this(limit, windowMillis, 4096);
    }

    public RateLimiter(int limit, long windowMillis, int maxKeys) {
        this.limit = limit;
        this.windowMillis = windowMillis;
        this.maxKeys = Math.max(1, maxKeys);
    }

    public boolean allow(String key) {
        return allow(key, System.currentTimeMillis());
    }

    public synchronized boolean allow(String key, long now) {
        Deque<Long> q = hits.get(key);
        long cutoff = now - windowMillis;
        if (q == null) {
            if (hits.size() >= maxKeys) {
                prune(cutoff);
            }
            while (hits.size() >= maxKeys) {
                Iterator<Map.Entry<String, Deque<Long>>> it = hits.entrySet().iterator();
                if (!it.hasNext()) break;
                it.next();
                it.remove();
            }
            q = new ArrayDeque<>();
            hits.put(key, q);
        }
        while (!q.isEmpty() && q.peekFirst() <= cutoff) {
            q.pollFirst();
        }
        if (q.size() >= limit) {
            return false;
        }
        q.addLast(now);
        return true;
    }

    private void prune(long cutoff) {
        Iterator<Map.Entry<String, Deque<Long>>> it = hits.entrySet().iterator();
        while (it.hasNext()) {
            Deque<Long> q = it.next().getValue();
            if (q.isEmpty() || q.peekLast() <= cutoff) {
                it.remove();
            }
        }
    }

    public synchronized int size() {
        return hits.size();
    }
}
