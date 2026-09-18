package dev.sdd.harness.openspec

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import java.nio.file.Files

class FileOpenSpecChangeSourceTest {
    @Test
    fun `only exact root openspec metadata participates in sorted fingerprints`() {
        val root = createTempDirectory("sdd-openspec-metadata")
        val change = root.resolve("openspec/changes/add-cache").createDirectories()
        change.resolve("proposal.md").writeText("proposal")
        change.resolve(".openspec.yaml").writeText("schema: spec-driven\n")
        change.resolve(".other").writeText("hidden")
        change.resolve("nested").createDirectories().resolve(".openspec.yaml").writeText("hidden")
        change.resolve(".hidden").createDirectories().resolve("visible.md").writeText("hidden")
        change.resolve(".sdd/runtime").createDirectories().resolve("visible.md").writeText("runtime")
        val source = FileOpenSpecChangeSource()

        val before = (source.load(root, ChangeId("add-cache")) as SddResult.Success).value.artifacts

        assertEquals(listOf(Path.of(".openspec.yaml"), Path.of("proposal.md")), before.map { it.path })
        change.resolve(".openspec.yaml").writeText("schema: custom\n")
        val after = (source.load(root, ChangeId("add-cache")) as SddResult.Success).value.artifacts
        kotlin.test.assertNotEquals(before[0].hash, after[0].hash)
        assertEquals(before[1], after[1])
    }

    @Test
    fun `missing OpenSpec change returns a typed failure`() {
        val root = createTempDirectory("sdd-openspec-missing")

        val result = FileOpenSpecChangeSource().load(root, ChangeId("missing"))

        assertEquals(
            SddResult.Failure(
                SddFailure(
                    FailureCode.CHANGE_NOT_FOUND,
                    "OpenSpec change 'missing' was not found",
                ),
            ),
            result,
        )
    }

    @Test
    fun `loads sorted OpenSpec artifacts with content hashes`() {
        val root = createTempDirectory("sdd-openspec-bundle")
        val change = root.resolve("openspec/changes/payment-limit").createDirectories()
        change.resolve("proposal.md").writeText("# Proposal\n\nAdd payment limits.\n")
        change.resolve("design.md").writeText("# Design\n\nReuse PaymentService.\n")
        change.resolve("tasks.md").writeText("# Tasks\n\n- Add contract.\n")
        change.resolve("specs/payment").createDirectories().resolve("spec.md")
            .writeText("# Payment Spec\n\nThe system MUST enforce limits.\n")
        change.resolve(".ignored").writeText("transient")

        val result = FileOpenSpecChangeSource().load(root, ChangeId("payment-limit"))

        val bundle = (result as SddResult.Success).value
        assertEquals(
            listOf(
                ChangeArtifact(Path.of("design.md"), ArtifactHash("43f0daf0a5167bec38edde7ab676a215eafd4cf4f99af95ba491f8e8cec5cae8")),
                ChangeArtifact(Path.of("proposal.md"), ArtifactHash("e19ad8817d0ba03d0f452c3b9b837faa5b9f7092324faf3bc099e33ff14bf219")),
                ChangeArtifact(Path.of("specs/payment/spec.md"), ArtifactHash("c427c61dbd61cca96638cb1cf51386425adf9d70458b7e4c55b4bba79dde978b")),
                ChangeArtifact(Path.of("tasks.md"), ArtifactHash("fa045b977effc595249bac0c525ecbcd2a981be1114e795bd0ccbe62f0f41765")),
            ),
            bundle.artifacts,
        )
    }

    @Test
    fun `rejects a change id that escapes the changes directory`() {
        val root = createTempDirectory("sdd-openspec-traversal")
        root.resolve("openspec/outside").createDirectories().resolve("proposal.md")
            .writeText("outside")

        val result = FileOpenSpecChangeSource().load(root, ChangeId("../outside"))

        assertEquals(
            FailureCode.CHANGE_NOT_FOUND,
            (result as SddResult.Failure).failure.code,
        )
    }

    @Test
    fun `rejects a change directory symlink that escapes the changes directory`() {
        val root = createTempDirectory("sdd-openspec-symlink")
        val changes = root.resolve("openspec/changes").createDirectories()
        val outside = root.resolve("outside").createDirectories()
        outside.resolve("proposal.md").writeText("outside")
        Files.createSymbolicLink(changes.resolve("linked"), outside)

        val result = FileOpenSpecChangeSource().load(root, ChangeId("linked"))

        assertEquals(
            FailureCode.CHANGE_NOT_FOUND,
            (result as SddResult.Failure).failure.code,
        )
    }
}
