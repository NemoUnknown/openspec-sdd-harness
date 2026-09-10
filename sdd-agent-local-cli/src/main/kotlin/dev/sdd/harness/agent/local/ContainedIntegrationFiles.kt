package dev.sdd.harness.agent.local

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.BasicFileAttributes

internal interface IntegrationFileAccess {
    fun readContained(root: Path, relativePath: Path): SddResult<ByteArray?>

    /** [expectedExisting] is the exact caller-authorized content; `null` means the target was absent. */
    fun install(
        root: Path,
        relativePath: Path,
        content: ByteArray,
        expectedExisting: ByteArray?,
    ): SddResult<Unit>
}

internal fun interface AtomicIntegrationMove {
    /**
     * Test seam invoked after the temporary sibling has been prepared but before it is published.
     * Publishing itself stays owned by this class so callers cannot accidentally turn an
     * exclusive create into a replacing move.
     */
    fun beforeMove(temporary: Path, target: Path, replace: Boolean)
}

public class ContainedIntegrationFiles internal constructor(
    private val atomicMove: AtomicIntegrationMove,
) : IntegrationFileAccess {
    public constructor() : this(AtomicIntegrationMove { _, _, _ -> })

    override fun readContained(root: Path, relativePath: Path): SddResult<ByteArray?> {
        val target = when (val resolution = containedTarget(root, relativePath)) {
            is SddResult.Failure -> return resolution
            is SddResult.Success -> resolution.value
        }
        return try {
            if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                SddResult.Success(null)
            } else {
                val attributes = Files.readAttributes(
                    target,
                    BasicFileAttributes::class.java,
                    LinkOption.NOFOLLOW_LINKS,
                )
                when {
                    attributes.isSymbolicLink -> ioFailure("integration target is a symbolic link")
                    !attributes.isRegularFile -> ioFailure("integration target is not a regular file")
                    else -> SddResult.Success(Files.readAllBytes(target))
                }
            }
        } catch (exception: IOException) {
            ioFailure("could not read integration target")
        } catch (exception: SecurityException) {
            ioFailure("could not read integration target")
        }
    }

    override fun install(
        root: Path,
        relativePath: Path,
        content: ByteArray,
        expectedExisting: ByteArray?,
    ): SddResult<Unit> {
        val target = when (val resolution = containedTarget(root, relativePath)) {
            is SddResult.Failure -> return resolution
            is SddResult.Success -> resolution.value
        }
        val actualExisting = when (val existing = readContained(root, relativePath)) {
            is SddResult.Failure -> return existing
            is SddResult.Success -> existing.value
        }
        if (!matchesExpectedTarget(actualExisting, expectedExisting)) {
            return integrationConflict("integration target changed during installation")
        }
        if (actualExisting?.contentEquals(content) == true) return SddResult.Success(Unit)

        val temporary = try {
            Files.createDirectories(target.parent)
            val validatedTarget = when (val resolution = containedTarget(root, relativePath)) {
                is SddResult.Failure -> return resolution
                is SddResult.Success -> resolution.value
            }
            Files.createTempFile(validatedTarget.parent, ".${validatedTarget.fileName}.sdd-", ".tmp")
        } catch (exception: IOException) {
            return ioFailure("could not prepare integration target")
        } catch (exception: SecurityException) {
            return ioFailure("could not prepare integration target")
        }

        try {
            Files.write(temporary, content)
            atomicMove.beforeMove(temporary, target, expectedExisting != null)
            if (expectedExisting != null) {
                val current = when (val read = readContained(root, relativePath)) {
                    is SddResult.Failure -> return failureAfterCleanup(temporary, read)
                    is SddResult.Success -> read.value
                }
                if (current == null || !current.contentEquals(expectedExisting)) {
                    return conflictAfterCleanup(temporary)
                }
                Files.move(temporary, target, ATOMIC_MOVE, REPLACE_EXISTING)
            } else {
                // A hard-link creation is an exclusive directory-entry publication: unlike
                // ATOMIC_MOVE, it never replaces a target another process created meanwhile.
                Files.createLink(target, temporary)
                Files.deleteIfExists(temporary)
            }
            return SddResult.Success(Unit)
        } catch (_: FileAlreadyExistsException) {
            return conflictAfterCleanup(temporary)
        } catch (exception: AtomicMoveNotSupportedException) {
            return ioFailure("atomic replacement is not supported for integration target${cleanupSuffix(temporary)}")
        } catch (exception: IOException) {
            return ioFailure("could not install integration target${cleanupSuffix(temporary)}")
        } catch (exception: SecurityException) {
            return ioFailure("could not install integration target${cleanupSuffix(temporary)}")
        }
    }

    private fun containedTarget(root: Path, relativePath: Path): SddResult<Path> {
        if (relativePath.isAbsolute) return invalidPath("integration path must be relative")
        val normalizedRelative = relativePath.normalize()
        if (normalizedRelative.startsWith("..")) return invalidPath("integration path escapes the repository")

        val normalizedRoot = root.toAbsolutePath().normalize()
        val target = normalizedRoot.resolve(normalizedRelative).normalize()
        if (!target.startsWith(normalizedRoot)) return invalidPath("integration path escapes the repository")

        val rootAttributes = try {
            Files.readAttributes(normalizedRoot, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (exception: IOException) {
            return ioFailure("could not inspect repository root")
        } catch (exception: SecurityException) {
            return ioFailure("could not inspect repository root")
        }
        if (rootAttributes.isSymbolicLink || !rootAttributes.isDirectory) {
            return ioFailure("repository root is not a real directory")
        }
        val realRoot = try {
            normalizedRoot.toRealPath(LinkOption.NOFOLLOW_LINKS)
        } catch (exception: IOException) {
            return ioFailure("could not resolve repository root")
        }

        var ancestor = normalizedRoot
        for (component in normalizedRelative) {
            ancestor = ancestor.resolve(component)
            val attributes = try {
                Files.readAttributes(ancestor, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (_: NoSuchFileException) {
                break
            } catch (exception: IOException) {
                return ioFailure("could not inspect integration path")
            } catch (exception: SecurityException) {
                return ioFailure("could not inspect integration path")
            }
            if (attributes.isSymbolicLink) return ioFailure("integration path contains a symbolic link")
            val realAncestor = try {
                ancestor.toRealPath(LinkOption.NOFOLLOW_LINKS)
            } catch (exception: IOException) {
                return ioFailure("could not resolve integration path")
            }
            if (!realAncestor.startsWith(realRoot)) {
                return ioFailure("integration path escapes the repository")
            }
        }
        return SddResult.Success(target)
    }

    private fun cleanupSuffix(temporary: Path): String =
        if (runCatching { Files.deleteIfExists(temporary) }.isSuccess) "" else "; temporary sibling cleanup failed"

    private fun matchesExpectedTarget(
        actual: ByteArray?,
        expected: ByteArray?,
    ): Boolean = if (expected == null) actual == null else actual?.contentEquals(expected) == true

    private fun failureAfterCleanup(temporary: Path, primary: SddResult.Failure): SddResult.Failure =
        SddResult.Failure(
            primary.failure.copy(message = primary.failure.message + cleanupSuffix(temporary)),
        )

    private fun conflictAfterCleanup(temporary: Path): SddResult.Failure =
        failureAfterCleanup(
            temporary,
            integrationConflict("integration target changed during installation"),
        )

    private fun integrationConflict(message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(FailureCode.INTEGRATION_CONFLICT, message))

    private fun invalidPath(message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(FailureCode.INTEGRATION_DATA_INVALID, message))

    private fun ioFailure(message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(FailureCode.IO_FAILURE, message))
}
