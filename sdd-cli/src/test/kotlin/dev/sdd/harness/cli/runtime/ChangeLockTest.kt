package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.Collections
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class ChangeLockTest {
    @Test
    fun `serializes same change within one JVM`() {
        val root = createTempDirectory("sdd-change-lock-same")
        val lock = ChangeLock()
        val entered = CountDownLatch(1)
        val secondAttempting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val maxConcurrency = AtomicInteger()
        val current = AtomicInteger()
        val protectedEntries = Collections.synchronizedList(mutableListOf<String>())
        val executor = Executors.newFixedThreadPool(2)

        try {
            val first = executor.submit(Callable<SddResult<Unit>> {
                lock.withLock(root, ChangeId("change-0001")) {
                    val now = current.incrementAndGet()
                    maxConcurrency.updateAndGet { maxOf(it, now) }
                    protectedEntries += "first"
                    entered.countDown()
                    assertTrue(secondAttempting.await(5, TimeUnit.SECONDS))
                    assertTrue(release.await(5, TimeUnit.SECONDS))
                    current.decrementAndGet()
                    SddResult.Success(Unit)
                }
            })
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val second = executor.submit(Callable<SddResult<Unit>> {
                secondAttempting.countDown()
                lock.withLock(root, ChangeId("change-0001")) {
                    val now = current.incrementAndGet()
                    maxConcurrency.updateAndGet { maxOf(it, now) }
                    protectedEntries += "second"
                    current.decrementAndGet()
                    SddResult.Success(Unit)
                }
            })
            release.countDown()
            val firstResult = first.get(5, TimeUnit.SECONDS)
            val secondResult = second.get(5, TimeUnit.SECONDS)
            assertTrue(firstResult is SddResult.Success<*>, "first=$firstResult second=$secondResult")
            assertTrue(secondResult is SddResult.Success<*>, "first=$firstResult second=$secondResult")
            assertEquals(1, maxConcurrency.get())
            assertEquals(listOf("first", "second"), protectedEntries)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `allows different changes to enter concurrently`() {
        val root = createTempDirectory("sdd-change-lock-different")
        val lock = ChangeLock()
        val bothEntered = CountDownLatch(2)
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val futures = listOf("change-0001", "change-0002").map { change ->
                executor.submit {
                    lock.withLock(root, ChangeId(change)) {
                        bothEntered.countDown()
                        assertTrue(release.await(5, TimeUnit.SECONDS))
                        SddResult.Success(Unit)
                    }
                }
            }
            assertTrue(bothEntered.await(5, TimeUnit.SECONDS))
            release.countDown()
            futures.forEach { it.get(5, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `serializes one change through a symlink repository alias`() {
        val root = createTempDirectory("sdd-change-lock-real")
        val aliasParent = createTempDirectory("sdd-change-lock-alias")
        val alias = aliasParent.resolve("repository")
        Files.createSymbolicLink(alias, root)
        val lock = ChangeLock()
        val entered = CountDownLatch(1)
        val secondAttempting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val first = executor.submit(Callable<SddResult<Unit>> {
                lock.withLock(root, ChangeId("change-0001")) {
                    entered.countDown()
                    assertTrue(secondAttempting.await(5, TimeUnit.SECONDS))
                    assertTrue(release.await(5, TimeUnit.SECONDS))
                    SddResult.Success(Unit)
                }
            })
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val second = executor.submit(Callable<SddResult<Unit>> {
                secondAttempting.countDown()
                lock.withLock(alias, ChangeId("change-0001")) { SddResult.Success(Unit) }
            })
            release.countDown()
            val firstResult = first.get(5, TimeUnit.SECONDS)
            val secondResult = second.get(5, TimeUnit.SECONDS)
            assertTrue(firstResult is SddResult.Success<*>, "first=$firstResult second=$secondResult")
            assertTrue(secondResult is SddResult.Success<*>, "first=$firstResult second=$secondResult")
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `propagates operation exceptions and releases the lock`() {
        val root = createTempDirectory("sdd-change-lock-exception")
        val lock = ChangeLock()

        assertFailsWith<IllegalStateException> {
            lock.withLock<Unit>(root, ChangeId("change-0001")) { throw IllegalStateException("boom") }
        }
        assertTrue(lock.withLock(root, ChangeId("change-0001")) { SddResult.Success(Unit) } is SddResult.Success)
    }
}
