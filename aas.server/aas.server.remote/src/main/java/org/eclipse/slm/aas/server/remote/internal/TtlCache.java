package org.eclipse.slm.aas.server.remote.internal;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A small thread-safe cache whose entries are fresh for a time (the cache's TTL, or one given per entry). Expired
 * entries stay until they are replaced or evicted, so that a caller can fall back to the last known value when
 * loading fails ({@link #stale}). At most {@code maxEntries} entries are kept; beyond that the least recently used one
 * is evicted (LRU), so a flood of new keys only displaces old ones. Loading runs outside the lock (two threads may
 * load the same key at once).
 *
 * <p>Internal: not API.
 */
public final class TtlCache<K, V> {

    private record Entry<V>(V value, Instant expiresAt) {
    }

    private final Duration ttl;
    private final Clock clock;
    private final LinkedHashMap<K, Entry<V>> entries;

    /**
     * @param ttl        how long an entry is fresh; {@link Duration#ZERO} disables caching (every get loads), except
     *                   for entries put with their own TTL
     * @param clock      the time source
     * @param maxEntries the most entries kept; the least recently used one is evicted beyond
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
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, Entry<V>> eldest) {
                return size() > maxEntries;
            }
        };
    }

    /**
     * The fresh value of {@code key}, or the value {@code loader} returns now (which is then cached). An exception
     * of the loader is passed on and leaves the cache unchanged.
     */
    public V get(K key, Supplier<V> loader) {
        var fresh = fresh(key);
        if (fresh.isPresent()) {
            return fresh.get();
        }
        var value = loader.get();
        put(key, value);
        return value;
    }

    /** The value of {@code key} if it is still fresh. */
    public Optional<V> fresh(K key) {
        synchronized (entries) {
            var entry = entries.get(key);
            return entry != null && clock.instant().isBefore(entry.expiresAt())
                    ? Optional.of(entry.value()) : Optional.empty();
        }
    }

    /** Caches {@code value} for {@code key} as fresh for the cache's TTL; nothing if that is 0. */
    public void put(K key, V value) {
        put(key, value, ttl);
    }

    /**
     * Caches {@code value} for {@code key} as fresh for {@code ttl}, whatever the cache's TTL (so a failure can be
     * remembered for a back-off also when caching is off); nothing if {@code ttl} is 0.
     */
    public void put(K key, V value, Duration ttl) {
        Objects.requireNonNull(value, "value");
        if (ttl.isZero() || ttl.isNegative()) {
            return;
        }
        synchronized (entries) {
            entries.put(key, new Entry<>(value, clock.instant().plus(ttl)));
        }
    }

    /** The last cached value of {@code key}, fresh or expired. */
    public Optional<V> stale(K key) {
        synchronized (entries) {
            return Optional.ofNullable(entries.get(key)).map(Entry::value);
        }
    }

    /** Removes {@code key}. */
    public void invalidate(K key) {
        synchronized (entries) {
            entries.remove(key);
        }
    }

    /** The number of entries, fresh or expired. */
    public int size() {
        synchronized (entries) {
            return entries.size();
        }
    }
}
