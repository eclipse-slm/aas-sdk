package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.slm.aas.server.remote.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TtlCacheTest {

    private final MutableClock clock = new MutableClock();
    private final AtomicInteger loads = new AtomicInteger();

    private String load() {
        return "v" + loads.incrementAndGet();
    }

    @Test
    void servesFreshEntriesAndReloadsExpiredOnes() {
        var cache = new TtlCache<String, String>(Duration.ofSeconds(10), clock, 100);
        assertThat(cache.get("a", this::load)).isEqualTo("v1");
        clock.advance(Duration.ofSeconds(9));
        assertThat(cache.get("a", this::load)).isEqualTo("v1");
        clock.advance(Duration.ofSeconds(1));
        assertThat(cache.get("a", this::load)).isEqualTo("v2");
        cache.invalidate("a");
        assertThat(cache.get("a", this::load)).isEqualTo("v3");
    }

    @Test
    void keepsTheStaleValueWhenLoadingFails() {
        var cache = new TtlCache<String, String>(Duration.ofSeconds(10), clock, 100);
        cache.get("a", this::load);
        clock.advance(Duration.ofMinutes(1));
        assertThatThrownBy(() -> cache.get("a", () -> {
            throw new IllegalStateException("registry down");
        })).hasMessage("registry down");
        assertThat(cache.stale("a")).contains("v1");
        assertThat(cache.stale("b")).isEmpty();
    }

    @Test
    void zeroTtlDisablesCachingAndTheSizeIsBounded() {
        var none = new TtlCache<String, String>(Duration.ZERO, clock, 100);
        none.get("a", this::load);
        assertThat(none.get("a", this::load)).isEqualTo("v2");
        assertThat(none.size()).isZero();

        var bounded = new TtlCache<Integer, String>(Duration.ofSeconds(10), clock, 2);
        bounded.put(1, "one");
        bounded.put(2, "two");
        assertThat(bounded.stale(1)).contains("one"); // 1 is now the most recently used
        bounded.put(3, "three");
        assertThat(bounded.size()).isEqualTo(2);
        assertThat(bounded.stale(2)).isEmpty();
        assertThat(bounded.stale(1)).contains("one");
        assertThat(bounded.stale(3)).contains("three");
    }

    @Test
    void entriesCanHaveTheirOwnTtl() {
        var cache = new TtlCache<String, String>(Duration.ofSeconds(10), clock, 100);
        cache.put("a", "short", Duration.ofSeconds(2));
        assertThat(cache.fresh("a")).contains("short");
        clock.advance(Duration.ofSeconds(2));
        assertThat(cache.fresh("a")).isEmpty();
        assertThat(cache.stale("a")).contains("short");
        cache.put("b", "none", Duration.ZERO);
        assertThat(cache.stale("b")).isEmpty();
    }

    @Test
    void entriesWithTheirOwnTtlAreKeptAlsoWhenCachingIsOff() {
        var none = new TtlCache<String, String>(Duration.ZERO, clock, 100);
        none.put("a", "ignored");
        assertThat(none.stale("a")).isEmpty();
        none.put("a", "back-off", Duration.ofSeconds(5));
        assertThat(none.fresh("a")).contains("back-off");
        clock.advance(Duration.ofSeconds(5));
        assertThat(none.fresh("a")).isEmpty();
    }
}
