package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ReadThroughCacheTest {
    @Test fun snapshotIsImmediateAndInvalidationPreservesItUntilFreshRead() {
        var now = 0L
        val cache = ReadThroughCache<String>(1_000) { now }
        assertNull(cache.peek())
        assertEquals("old", cache.read { "old" })
        now = 500
        assertEquals("old", cache.read { error("must not load") })
        cache.invalidate()
        assertEquals("old", cache.peek())
        assertEquals("new", cache.read { "new" })
        now = 1_501
        assertEquals("fresh", cache.read { "fresh" })
    }

    @Test fun failedRefreshDoesNotEraseLastSuccessfulLibrary() {
        val cache = ReadThroughCache<String>(1_000) { 0L }
        cache.read { "library" }
        try { cache.read(force = true) { error("read failure") } } catch (_: IllegalStateException) { }
        assertEquals("library", cache.peek())
        assertEquals("updated", cache.read(force = true) { "updated" })
    }

    @Test fun concurrentServiceAndPageReadersOnlyLoadOnce() {
        val cache = ReadThroughCache<String>(1_000) { 0L }
        val calls = AtomicInteger()
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(4)
        try {
            val readers = (1..4).map { executor.submit<String> {
                start.await()
                cache.read { calls.incrementAndGet(); "shared" }
            } }
            start.countDown()
            readers.forEach { assertEquals("shared", it.get(3, TimeUnit.SECONDS)) }
            assertEquals(1, calls.get())
        } finally { executor.shutdownNow() }
    }
}
