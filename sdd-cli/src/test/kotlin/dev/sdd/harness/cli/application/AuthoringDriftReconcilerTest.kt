package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.FakeOpenSpecCli
import dev.sdd.harness.core.authoring.*
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.*
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AuthoringDriftReconcilerTest {
    @Test
    fun `added and deleted glob members produce exact external bindings`() {
        val root = Files.createTempDirectory("sdd-glob-drift-")
        val directory = root.resolve("openspec/changes/add-cache/docs")
        Files.createDirectories(directory)
        Files.writeString(directory.resolve("a.md"), "A\n")
        val artifact = AuthoringArtifactId("proposal")
        val plan = AuthoringPlan(SchemaIdentity("spec-driven", ArtifactHash(ZERO)),
            listOf(AuthoringArtifactNode(artifact, emptySet(), listOf(GeneratedTarget("docs/*.md", true)))),
            SemanticArtifactMapping(artifact, emptySet(), emptySet(), artifact), emptySet())
        val prior = ArtifactRevision(artifact, 1, listOf(binding("a.md", "A\n")), RevisionProducer.AGENT, ExecutionId("exec-0001"))
        val state = AuthoringState(ChangeId("add-cache"), "spec-driven", ArtifactHash(ZERO), ArtifactHash(ZERO),
            ContentBinding(".sdd/changes/add-cache/intake.md", ArtifactHash(ZERO)), listOf(prior), emptyList(), emptyList())
        val reconciler = AuthoringDriftReconciler(FakeOpenSpecCli())

        Files.writeString(directory.resolve("b.md"), "B\n")
        val added = (reconciler.inspect(root, plan, state) as SddResult.Success).value
        val addedRevision = assertIs<DriftInspection.ValidExternalRevisions>(added).revisions.single()
        assertEquals(listOf("a.md", "b.md"), addedRevision.files.map { it.path.substringAfterLast('/') })

        Files.delete(directory.resolve("a.md"))
        val deleted = (reconciler.inspect(root, plan, state) as SddResult.Success).value
        val deletedRevision = assertIs<DriftInspection.ValidExternalRevisions>(deleted).revisions.single()
        assertEquals(listOf("b.md"), deletedRevision.files.map { it.path.substringAfterLast('/') })
    }

    private fun binding(name: String, content: String): ContentBinding = ContentBinding(
        "openspec/changes/add-cache/docs/$name", ArtifactHash(authoringHash(content.encodeToByteArray())))

    private companion object { const val ZERO = "0000000000000000000000000000000000000000000000000000000000000000" }
}
