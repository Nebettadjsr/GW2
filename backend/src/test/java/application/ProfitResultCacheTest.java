package application;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** STORY-PERF-418: lifetime and size bounds of the Crafting Profit result cache. */
class ProfitResultCacheTest {

    private static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-02T10:00:00Z");
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final MutableClock clock = new MutableClock();

    private static ProfitResultCache.Key key(String account, String fp) {
        return new ProfitResultCache.Key(account, fp);
    }

    private static void put(ProfitResultCache<String> cache, ProfitResultCache.Key key, String value) {
        var claim = cache.claim(key);
        assertTrue(claim.leader());
        cache.complete(key, claim, value, true);
    }

    @Test
    void entryExpiresAfterTheTimeToLive() {
        var cache = new ProfitResultCache<String>(clock);
        put(cache, key("a", "1"), "v");
        clock.now = clock.now.plusSeconds(59);
        assertEquals("v", cache.claim(key("a", "1")).hit());
        clock.now = clock.now.plusSeconds(2);
        var claim = cache.claim(key("a", "1"));
        assertNull(claim.hit(), "an entry older than 60 s is not served");
        assertTrue(claim.leader());
    }

    @Test
    void timeToLiveNeverExceedsSixtySecondsEvenIfConfiguredLonger() {
        var cache = new ProfitResultCache<String>(clock, Duration.ofMinutes(10), 2, 300);
        put(cache, key("a", "1"), "v");
        clock.now = clock.now.plusSeconds(61);
        assertNull(cache.claim(key("a", "1")).hit());
    }

    @Test
    void holdsAtMostTwoEntriesPerAccountAndDropsTheLeastRecentlyUsed() {
        var cache = new ProfitResultCache<String>(clock);
        put(cache, key("a", "1"), "1");
        put(cache, key("a", "2"), "2");
        assertNotNull(cache.claim(key("a", "1")).hit());   // touch 1: 2 is now least recently used
        put(cache, key("a", "3"), "3");
        assertEquals(2, cache.size());
        assertEquals("1", cache.claim(key("a", "1")).hit());
        assertEquals("3", cache.claim(key("a", "3")).hit());
        assertNull(cache.claim(key("a", "2")).hit());
    }

    @Test
    void overallSizeIsBounded() {
        var cache = new ProfitResultCache<String>(clock, Duration.ofSeconds(60), 2, 5);
        for (int i = 0; i < 20; i++) put(cache, key("acc" + i, "x"), "v");
        assertEquals(5, cache.size());
    }

    @Test
    void invalidatingAnAccountRemovesItsEntriesAndKeepsARunningCalculationFromBeingStored() {
        var cache = new ProfitResultCache<String>(clock);
        put(cache, key("a", "1"), "v");
        put(cache, key("b", "1"), "w");
        var running = cache.claim(key("a", "2"));
        cache.invalidateAccount("a");
        cache.complete(key("a", "2"), running, "late", true);
        assertNull(cache.claim(key("a", "1")).hit());
        assertNull(cache.claim(key("a", "2")).hit());
        assertEquals("w", cache.claim(key("b", "1")).hit());
    }

    @Test
    void uncacheableResultIsDeliveredButNotStored() {
        var cache = new ProfitResultCache<String>(clock);
        var claim = cache.claim(key("a", "1"));
        cache.complete(key("a", "1"), claim, "provisional", false);
        assertEquals(0, cache.size());
        assertEquals("provisional", claim.flight().join());
    }
}
