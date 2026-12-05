package org.eclipse.slm.aas.server.remote.internal;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * A small thread-safe cache whose entries are fresh for a fixed time. Expired entries stay until they are replaced or
 * evicted, so that a caller can fall back to the last known value when loading fails ({@link #stale}). With more
 * than {@code maxEntries} entries the expired ones are removed, and if that is not enough, all of them.
 *
 * <p>Internal: not API.
 */
public final class TtlCache<K, V> {

    private record Entry<V>(V value, Instant expiresAt) {
    }

    private final Duration ttl;
    private final Clock clock;
    private final int maxEntries;
    private final ConcurrentHashMap<K, Entry<V>> entries = new ConcurrentHashMap<>();

    /**
     * @param ttl        how long an entry is fresh; {@link Duration#ZERO} disables caching (every get loads)
     * @param clock      the time source
     * @param maxEntries the size above which entries are evicted
     */
    public TtlCache(Duration ttl, Clock clock, int maxEntries) {
        this.ttl = Objects.requireNonNull(ttl, "ttl");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must not be negative: " + ttl);
        }
        if (maxEntries < 1) {
            throw new IllegalArgumentException("maxEntries must be positive: " + maxEntries);
        }
        this.maxEntries = maxEntries;
    }

    /**
     * The fresh value of {@code key}, or the value {@code loader} returns now (which is then cached). An exception
     * of the loader is passed on and leaves the cache unchanged.
     */
    public V get(K key, Supplier<V> loader) {
        var entry = entries.get(key);
        if (entry != null && clock.instant().isBefore(entry.expiresAt())) {
            return entry.value();
        }
        var value = loader.get();
        put(key, value);
        return value;
    }

    /** Caches {@code value} for {@code key} as fresh. */
    public void put(K key, V value) {
        if (ttl.isZero()) {
            return;
        }
        entries.put(key, new Entry<>(Objects.requireNonNull(value, "value"), clock.instant().plus(ttl)));
        if (entries.size() > maxEntries) {
            var now = clock.instant();
            entries.values().removeIf(e -> !now.isBefore(e.expiresAt()));
            if (entries.size() > maxEntries) {
                entries.clear();
            }
        }
    }

    /** The last cached value of {@code key}, fresh or expired. */
    public Optional<V> stale(K key) {
        return Optional.ofNullable(entries.get(key)).map(Entry::value);
    }

    /** Removes {@code key}. */
    public void invalidate(K key) {
        entries.remove(key);
    }

    /** The number of entries, fresh or expired. */
    public int size() {
        return entries.size();
    }
}
