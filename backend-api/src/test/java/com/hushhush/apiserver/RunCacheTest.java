package com.hushhush.apiserver;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

/** RunCache behaviour. Uncompiled, unrun. */
class RunCacheTest {

    private static Map<String, Object> m(String tag) { return Map.of("tag", tag); }

    @Test
    void putThenGetByNameAndByLatest() {
        var c = new RunCache(5);
        c.put("r1", "a.xlsx", m("a"));
        assertEquals("a", c.get("r1", "a.xlsx").orElseThrow().get("tag"));
        assertEquals("a", c.get("r1", null).orElseThrow().get("tag"));
        assertTrue(c.get("r1", "other.xlsx").isEmpty());
        assertTrue(c.get("nope", null).isEmpty());
        assertTrue(c.get("nope", "a.xlsx").isEmpty());
    }

    @Test
    void sameRunIdUnderTwoNamesStaysApartAndLatestWins() {
        var c = new RunCache(5);
        c.put("r1", "one.xlsx", m("one"));
        c.put("r1", "two.xlsx", m("two"));
        assertEquals("one", c.get("r1", "one.xlsx").orElseThrow().get("tag"));
        assertEquals("two", c.get("r1", "two.xlsx").orElseThrow().get("tag"));
        assertEquals("two", c.get("r1", null).orElseThrow().get("tag"));
    }

    @Test
    void leastRecentlyUsedEntryIsEvictedAndAReadRefreshesIt() {
        var c = new RunCache(3);
        c.put("r1", "n", m("1"));
        c.put("r2", "n", m("2"));
        c.put("r3", "n", m("3"));
        assertTrue(c.get("r1", "n").isPresent());   // r1 is now the most recent, r2 the oldest
        c.put("r4", "n", m("4"));
        assertTrue(c.get("r2", "n").isEmpty(), "r2 evicted");
        assertTrue(c.get("r1", "n").isPresent());
        assertTrue(c.get("r3", "n").isPresent());
        assertTrue(c.get("r4", "n").isPresent());
    }

    @Test
    void evictedRunWithStaleLatestPointerReturnsEmptyNotAnException() {
        var c = new RunCache(1);
        c.put("r1", "n", m("1"));
        c.put("r2", "n", m("2"));
        assertTrue(assertDoesNotThrow(() -> c.get("r1", null)).isEmpty());
        assertTrue(c.get("r2", null).isPresent());
    }

    @Test
    void concurrentPutAndGetDoNotThrowAndNeverExceedMax() throws Exception {
        var c = new RunCache(10);
        var pool = Executors.newFixedThreadPool(8);
        var fs = new java.util.ArrayList<Future<?>>();
        for (int t = 0; t < 8; t++) {
            final int id = t;
            fs.add(pool.submit(() -> {
                for (int i = 0; i < 500; i++) { c.put("r" + (i % 25), "n" + id, m("x")); c.get("r" + (i % 25), null); }
            }));
        }
        for (var f : fs) f.get(30, TimeUnit.SECONDS);
        pool.shutdownNow();
        int present = 0;
        for (int r = 0; r < 25; r++) for (int n = 0; n < 8; n++) if (c.get("r" + r, "n" + n).isPresent()) present++;
        assertTrue(present <= 10, "present " + present);
    }
}
