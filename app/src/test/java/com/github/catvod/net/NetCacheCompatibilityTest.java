package com.github.catvod.net;

import org.junit.Test;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.Assert.*;

public class NetCacheCompatibilityTest {
    private static CacheOptions options(String json) { return CacheOptions.from(json); }

    @Test public void concurrentCallersShareOneInFlightLoad() {
        AtomicLong clock = new AtomicLong();
        NetCache cache = new NetCache(clock::get, System::currentTimeMillis, null, null, null);
        AtomicInteger loads = new AtomicInteger();
        CompletableFuture<String> loading = new CompletableFuture<>();
        CacheOptions policy = options("{\"ttl\":60000,\"stale\":false}");
        CompletableFuture<String> first = cache.cached("home", policy, () -> {
            loads.incrementAndGet(); return loading;
        });
        CompletableFuture<String> second = cache.cached("home", policy, () -> {
            loads.incrementAndGet(); return CompletableFuture.completedFuture("[]");
        });
        assertEquals(1, loads.get());
        loading.complete("{\"list\":[]}");
        assertEquals("{\"list\":[]}", first.join());
        assertEquals("{\"list\":[]}", second.join());
        assertEquals("{\"list\":[]}", cache.peek("home"));
        cache.close();
    }

    @Test public void staleValueReturnsImmediatelyWhileRefreshRuns() {
        AtomicLong clock = new AtomicLong();
        NetCache cache = new NetCache(clock::get, System::currentTimeMillis, null, null, null);
        CacheOptions policy = options("{\"ttl\":10,\"stale\":true}");
        assertEquals("{\"items\":[1]}", cache.cached("detail", policy,
                () -> CompletableFuture.completedFuture("{\"items\":[1]}")).join());
        clock.set(11_000_000L);
        CompletableFuture<String> refresh = new CompletableFuture<>();
        assertEquals("{\"items\":[1]}", cache.cached("detail", policy, () -> refresh).join());
        refresh.complete("{\"items\":[2]}");
        assertEquals("{\"items\":[2]}", cache.peek("detail"));
        cache.close();
    }

    @Test public void persistentEntriesRestoreAcrossCacheOwners() {
        Map<String,String> disk = new HashMap<>();
        AtomicLong clock = new AtomicLong();
        NetCache first = new NetCache(clock::get, () -> 1000L, disk::get, disk::put, disk::remove);
        CacheOptions policy = options("{\"ttl\":60000,\"persist\":true}");
        assertEquals("{\"ok\":true}", first.cached("site/home", policy,
                () -> CompletableFuture.completedFuture("{\"ok\":true}")).join());
        first.close();
        NetCache second = new NetCache(clock::get, () -> 1001L, disk::get, disk::put, disk::remove);
        assertEquals("{\"ok\":true}", second.cached("site/home", policy,
                () -> CompletableFuture.completedFuture("{\"ok\":false}")).join());
        second.close();
    }

    @Test public void zeroTtlBypassesStorageAndUnknownOptionsAreRejected() {
        NetCache cache = new NetCache();
        AtomicInteger loads = new AtomicInteger();
        CacheOptions noCache = options("{\"ttl\":0}");
        cache.cached("x", noCache, () -> {
            loads.incrementAndGet(); return CompletableFuture.completedFuture("[]");
        }).join();
        cache.cached("x", noCache, () -> {
            loads.incrementAndGet(); return CompletableFuture.completedFuture("[]");
        }).join();
        assertEquals(2, loads.get());
        assertNull(cache.peek("x"));
        try {
            options("{\"ttl\":100,\"surprise\":true}");
            fail("unknown cache options must be rejected");
        } catch (IllegalArgumentException expected) { }
        cache.close();
    }

    @Test public void closeCancelsInFlightLoaderAndPreventsLateCacheWrite() {
        Map<String,String> disk = new HashMap<>();
        NetCache cache = new NetCache(System::nanoTime, System::currentTimeMillis,
                disk::get, disk::put, disk::remove);
        CompletableFuture<String> loading = new CompletableFuture<>();
        CompletableFuture<String> result = cache.cached("x", options("{\"ttl\":1000,\"persist\":true}"), () -> loading);
        cache.close();
        assertTrue(result.isCompletedExceptionally());
        assertTrue(loading.isCancelled());
        assertTrue(disk.isEmpty());
    }
}
