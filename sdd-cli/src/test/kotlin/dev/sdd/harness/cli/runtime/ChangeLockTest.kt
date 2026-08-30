package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.io.File
import java.net.URLClassLoader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.Collections
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createFile
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class ChangeLockTest {
    @Test
    fun `serializes one change across separate JVM processes`() {
        val root = createTempDirectory("sdd-change-lock-process")
        val synchronization = createTempDirectory("sdd-change-lock-process-sync")
        val log = synchronization.resolve("critical-sections.log")
        val firstAttempted = synchronization.resolve("first-attempted")
        val firstEntered = synchronization.resolve("first-entered")
        val releaseFirst = synchronization.resolve("release-first")
        val secondAttempted = synchronization.resolve("second-attempted")
        val secondEntered = synchronization.resolve("second-entered")

        val first = startHelper(root, "first", log, firstAttempted, firstEntered, releaseFirst)
        assertTrue(awaitExists(firstAttempted, 10, TimeUnit.SECONDS), "first JVM did not attempt the lock")
        assertTrue(awaitExists(firstEntered, 10, TimeUnit.SECONDS), "first JVM did not enter the critical section")

        val second = startHelper(root, "second", log, secondAttempted, secondEntered, null)
        assertTrue(awaitExists(secondAttempted, 10, TimeUnit.SECONDS), "second JVM did not attempt the lock")
        assertFalse(
            awaitExists(secondEntered, 750, TimeUnit.MILLISECONDS),
            "second JVM entered while the first JVM still held the file lock",
        )

        releaseFirst.createFile()
        assertTrue(first.waitFor(10, TimeUnit.SECONDS), "first JVM did not exit")
        assertTrue(second.waitFor(10, TimeUnit.SECONDS), "second JVM did not exit")
        val firstOutput = first.inputStream.readAllBytes().decodeToString()
        val secondOutput = second.inputStream.readAllBytes().decodeToString()
        assertEquals(0, first.exitValue(), firstOutput)
        assertEquals(0, second.exitValue(), secondOutput)
        assertEquals(listOf("first", "second"), log.readLines())
        assertTrue(secondEntered.exists())
    }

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

    private fun startHelper(
        root: Path,
        label: String,
        log: Path,
        attempted: Path,
        entered: Path,
        release: Path?,
    ): Process = ProcessBuilder(
        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
        "-cp",
        testJvmClasspath(),
        ChangeLockProcessHelper::class.java.name,
        root.toString(),
        "change-0001",
        label,
        log.toString(),
        attempted.toString(),
        entered.toString(),
        release?.toString() ?: "-",
    ).redirectErrorStream(true).start()

    private fun testJvmClasspath(): String {
        val loaderEntries = generateSequence(Thread.currentThread().contextClassLoader) { it.parent }
            .filterIsInstance<URLClassLoader>()
            .flatMap { it.getURLs().asSequence() }
            .filter { it.protocol == "file" }
            .map { Path.of(it.toURI()).toString() }
            .toList()
        val systemEntries = System.getProperty("java.class.path")
            .split(File.pathSeparator)
            .filter(String::isNotBlank)
        return (loaderEntries + systemEntries).distinct().joinToString(File.pathSeparator)
    }

    private fun awaitExists(path: Path, timeout: Long, unit: TimeUnit): Boolean {
        val deadline = System.nanoTime() + unit.toNanos(timeout)
        while (System.nanoTime() < deadline) {
            if (path.exists()) return true
            Thread.sleep(10)
        }
        return path.exists()
    }
}

internal object ChangeLockProcessHelper {
    @JvmStatic
    fun main(arguments: Array<String>) {
        val root = Path.of(arguments[0])
        val changeId = ChangeId(arguments[1])
        val label = arguments[2]
        val log = Path.of(arguments[3])
        val attempted = Path.of(arguments[4])
        val entered = Path.of(arguments[5])
        val release = arguments[6].takeUnless { it == "-" }?.let { Path.of(it) }
        Files.writeString(attempted, label, StandardOpenOption.CREATE_NEW)

        val result = ChangeLock().withLock(root, changeId) {
            Files.writeString(entered, label, StandardOpenOption.CREATE_NEW)
            if (release != null && !awaitRelease(release, 10, TimeUnit.SECONDS)) {
                error("Timed out waiting for release marker")
            }
            Files.writeString(log, "$label\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            SddResult.Success(Unit)
        }
        check(result is SddResult.Success<*>) { result.toString() }
    }

    private fun awaitRelease(path: Path, timeout: Long, unit: TimeUnit): Boolean {
        val deadline = System.nanoTime() + unit.toNanos(timeout)
        while (System.nanoTime() < deadline) {
            if (path.exists()) return true
            Thread.sleep(10)
        }
        return path.exists()
    }
}
