package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.nio.channels.FileChannel
import java.nio.file.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal class ChangeLock {
    fun <T> withLock(root: Path, changeId: ChangeId, operation: () -> SddResult<T>): SddResult<T> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) return failure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: ${changeId.value}")
        val resolved = lockPath(root, changeId); if (resolved is SddResult.Failure) return resolved
        val path = (resolved as SddResult.Success).value
        val local = localLocks.computeIfAbsent(path) { ReentrantLock() }
        return local.withLock { withFileLock(path, operation) }
    }

    private fun lockPath(root: Path, changeId: ChangeId): SddResult<Path> {
        val repository = root.toAbsolutePath().normalize(); val real = try { repository.toRealPath() } catch (error: Exception) { return failure(FailureCode.IO_FAILURE, "Could not resolve repository root: ${error.message}") }
        var current = repository
        listOf(".sdd", "runtime", "locks").forEach { name -> current = current.resolve(name); ensureDirectory(repository, real, current).let { if (it is SddResult.Failure) return it } }
        val lockDirectory = current.toRealPath()
        val target = lockDirectory.resolve("${changeId.value}.lock")
        validateExisting(lockDirectory, target, lockDirectory).let { if (it is SddResult.Failure) return it }
        return SddResult.Success(target)
    }

    private fun ensureDirectory(repository: Path, realRepository: Path, directory: Path): SddResult<Unit> {
        validateExisting(repository, directory, realRepository).let { if (it is SddResult.Failure) return it }
        return try {
            if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                try { Files.createDirectory(directory) } catch (_: FileAlreadyExistsException) { /* A concurrent writer installed it. */ }
            }
            if (!Files.isDirectory(directory)) failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime lock path is not a directory") else validateExisting(repository, directory, realRepository)
        } catch (error: Exception) { failure(FailureCode.IO_FAILURE, "Could not create lock directory: ${error.message}") }
    }

    private fun validateExisting(container: Path, target: Path, realContainer: Path): SddResult<Unit> {
        val base = container.toAbsolutePath().normalize(); val requested = target.toAbsolutePath().normalize(); if (!requested.startsWith(base)) return failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime path escapes its declared root")
        var current = base
        base.relativize(requested).forEach { part -> current = current.resolve(part); if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) { val real = try { current.toRealPath() } catch (error: Exception) { return failure(FailureCode.IO_FAILURE, "Could not resolve runtime path: ${error.message}") }; if (!real.startsWith(realContainer)) return failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime path escapes its declared root") } }
        return SddResult.Success(Unit)
    }

    private fun <T> withFileLock(path: Path, operation: () -> SddResult<T>): SddResult<T> {
        val channel = try { FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE) }
        catch (error: Exception) { return failure(FailureCode.IO_FAILURE, "Could not acquire change lock: ${error.message}") }
        val fileLock = try { channel.lock() }
        catch (error: Exception) {
            try { channel.close() } catch (_: Exception) {}
            return failure(FailureCode.IO_FAILURE, "Could not acquire change lock: ${error.message}")
        }
        val result = try {
            operation()
        } catch (error: Throwable) {
            try { fileLock.release() } catch (release: Exception) { error.addSuppressed(release) }
            try { channel.close() } catch (close: Exception) { error.addSuppressed(close) }
            throw error
        }
        try {
            fileLock.release()
            channel.close()
        } catch (error: Exception) {
            try { channel.close() } catch (_: Exception) {}
            return failure(FailureCode.IO_FAILURE, "Could not release change lock: ${error.message}")
        }
        return result
    }

    private fun failure(code: FailureCode, message: String) = SddResult.Failure(SddFailure(code, message))
    private companion object { val localLocks = ConcurrentHashMap<Path, ReentrantLock>() }
}
