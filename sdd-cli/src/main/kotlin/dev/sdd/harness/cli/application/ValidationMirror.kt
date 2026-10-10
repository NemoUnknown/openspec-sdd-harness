package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.PromotionFiles
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal class ValidationMirror {
    fun create(root: Path, id: ExecutionId, change: ChangeId, operations: List<Pair<Path, ByteArray?>>): Path {
        val mirror = root.resolve(".sdd/runtime/validation/${id.value}")
        cleanup(root, id)
        PromotionFiles.directories(root, mirror)
        for (relative in listOf("openspec/config.yaml", "openspec/schemas", "openspec/specs", "openspec/changes/${change.value}")) {
            val source = PromotionFiles.checked(root, root.resolve(relative))
            if (!Files.exists(source, NOFOLLOW_LINKS)) continue
            Files.walk(source).use { entries -> entries.forEach { entry ->
                PromotionFiles.checked(root, entry)
                val destination = mirror.resolve(root.relativize(entry))
                if (Files.isDirectory(entry, NOFOLLOW_LINKS)) PromotionFiles.directories(root, destination)
                else {
                    val bytes = PromotionFiles.bytes(root, entry)
                    PromotionFiles.directories(root, destination.parent)
                    Files.write(destination, bytes)
                }
            } }
        }
        val directory = mirror.resolve("openspec/changes/${change.value}")
        operations.forEach { (path, bytes) ->
            val target = PromotionFiles.checked(root, directory.resolve(path))
            if (bytes == null) Files.deleteIfExists(target)
            else { PromotionFiles.directories(root, target.parent); Files.write(target, bytes) }
        }
        return mirror
    }

    fun cleanup(root: Path, id: ExecutionId) {
        val directory = PromotionFiles.checked(root, root.resolve(".sdd/runtime/validation/${id.value}"))
        if (!Files.exists(directory, NOFOLLOW_LINKS)) return
        // Preflight every entry: never partially remove an unexpectedly replaced tree.
        val entries = Files.walk(directory).use { it.toList() }
        entries.forEach { PromotionFiles.checked(root, it) }
        entries.sortedByDescending { it.nameCount }.forEach { Files.delete(it) }
    }
}
