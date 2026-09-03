package dev.sdd.harness.agent.local

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.BasicFileAttributes

internal interface IntegrationFileAccess {
    fun readContained(root: Path, relativePath: Path): SddResult<ByteArray?>
    fun install(root: Path, relativePath: Path, content: ByteArray, replace: Boolean): SddResult<Unit>
}

internal fun interface AtomicIntegrationMove {
    fun move(temporary: Path, target: Path, replace: Boolean)
}

public class ContainedIntegrationFiles internal constructor(
    private val atomicMove: AtomicIntegrationMove,
) : IntegrationFileAccess {
    public constructor() : this(AtomicIntegrationMove { temporary, target, replace ->
        if (replace) {
            Files.move(temporary, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } else {
            Files.move(temporary, target, ATOMIC_MOVE)
        }
    })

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
                    attributes.isSymbolicLink -> ioFailure("integration target is a symbolic link: $relativePath")
                    !attributes.isRegularFile -> ioFailure("integration target is not a regular file: $relativePath")
                    else -> SddResult.Success(Files.readAllBytes(target))
                }
            }
        } catch (exception: IOException) {
            ioFailure("could not read integration target $relativePath: ${exception.message}")
        } catch (exception: SecurityException) {
            ioFailure("could not read integration target $relativePath: ${exception.message}")
        }
    }

    override fun install(root: Path, relativePath: Path, content: ByteArray, replace: Boolean): SddResult<Unit> {
        val target = when (val resolution = containedTarget(root, relativePath)) {
            is SddResult.Failure -> return resolution
            is SddResult.Success -> resolution.value
        }
        when (val existing = readContained(root, relativePath)) {
            is SddResult.Failure -> return existing
            is SddResult.Success -> {
                if (existing.value != null && existing.value.contentEquals(content)) return SddResult.Success(Unit)
                if (existing.value != null && !replace) {
                    return SddResult.Failure(
                        SddFailure(FailureCode.INTEGRATION_CONFLICT, "integration target already differs: $relativePath"),
                    )
                }
            }
        }

        val temporary = try {
            Files.createDirectories(target.parent)
            val validatedTarget = when (val resolution = containedTarget(root, relativePath)) {
                is SddResult.Failure -> return resolution
                is SddResult.Success -> resolution.value
            }
            Files.createTempFile(validatedTarget.parent, ".${validatedTarget.fileName}.sdd-", ".tmp")
        } catch (exception: IOException) {
            return ioFailure("could not prepare integration target $relativePath: ${exception.message}")
        } catch (exception: SecurityException) {
            return ioFailure("could not prepare integration target $relativePath: ${exception.message}")
        }

        try {
            Files.write(temporary, content)
            atomicMove.move(temporary, target, replace)
            return SddResult.Success(Unit)
        } catch (exception: AtomicMoveNotSupportedException) {
            deleteTemporarySibling(temporary)
            return ioFailure("atomic replacement is not supported for integration target $relativePath")
        } catch (exception: IOException) {
            deleteTemporarySibling(temporary)
            return ioFailure("could not install integration target $relativePath: ${exception.message}")
        } catch (exception: SecurityException) {
            deleteTemporarySibling(temporary)
            return ioFailure("could not install integration target $relativePath: ${exception.message}")
        }
    }

    private fun containedTarget(root: Path, relativePath: Path): SddResult<Path> {
        if (relativePath.isAbsolute) return invalidPath("integration path must be relative: $relativePath")
        val normalizedRelative = relativePath.normalize()
        if (normalizedRelative.startsWith("..")) return invalidPath("integration path escapes the repository: $relativePath")

        val normalizedRoot = root.toAbsolutePath().normalize()
        val target = normalizedRoot.resolve(normalizedRelative).normalize()
        if (!target.startsWith(normalizedRoot)) return invalidPath("integration path escapes the repository: $relativePath")

        val rootAttributes = try {
            Files.readAttributes(normalizedRoot, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (exception: IOException) {
            return ioFailure("could not inspect repository root $normalizedRoot: ${exception.message}")
        } catch (exception: SecurityException) {
            return ioFailure("could not inspect repository root $normalizedRoot: ${exception.message}")
        }
        if (rootAttributes.isSymbolicLink || !rootAttributes.isDirectory) {
            return ioFailure("repository root is not a real directory: $normalizedRoot")
        }
        val realRoot = try {
            normalizedRoot.toRealPath(LinkOption.NOFOLLOW_LINKS)
        } catch (exception: IOException) {
            return ioFailure("could not resolve repository root $normalizedRoot: ${exception.message}")
        }

        var ancestor = normalizedRoot
        for (component in normalizedRelative) {
            ancestor = ancestor.resolve(component)
            val attributes = try {
                Files.readAttributes(ancestor, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (_: NoSuchFileException) {
                break
            } catch (exception: IOException) {
                return ioFailure("could not inspect integration path $relativePath: ${exception.message}")
            } catch (exception: SecurityException) {
                return ioFailure("could not inspect integration path $relativePath: ${exception.message}")
            }
            if (attributes.isSymbolicLink) return ioFailure("integration path contains a symbolic link: $relativePath")
            val realAncestor = try {
                ancestor.toRealPath(LinkOption.NOFOLLOW_LINKS)
            } catch (exception: IOException) {
                return ioFailure("could not resolve integration path $relativePath: ${exception.message}")
            }
            if (!realAncestor.startsWith(realRoot)) {
                return ioFailure("integration path escapes the repository: $relativePath")
            }
        }
        return SddResult.Success(target)
    }

    private fun deleteTemporarySibling(temporary: Path) {
        runCatching { Files.deleteIfExists(temporary) }
    }

    private fun invalidPath(message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(FailureCode.INTEGRATION_DATA_INVALID, message))

    private fun ioFailure(message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(FailureCode.IO_FAILURE, message))
}
