package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.FakeOpenSpecCli
import dev.sdd.harness.cli.runtime.*
import dev.sdd.harness.core.authoring.*
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.*
import dev.sdd.harness.openspec.*
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.*
import kotlin.test.*

class ArtifactPromotionServiceTest {
    @Test fun `valid multi file candidate publishes exact bytes after mirror validation`() {
        val f = Fixture()
        val request = f.request(f.write("specs/auth/spec.md", "auth\n"), f.write("specs/session/spec.md", "session\n"))
        f.validate = { mirror ->
            assertFalse(f.change.resolve("specs/auth/spec.md").exists())
            assertEquals("auth\n", mirror.resolve("openspec/changes/demo/specs/auth/spec.md").readText())
            assertEquals("config\n", mirror.resolve("openspec/config.yaml").readText())
            assertEquals("main\n", mirror.resolve("openspec/specs/main/spec.md").readText())
            assertFalse(mirror.resolve("openspec/changes/other").exists())
            true
        }
        val result = success(f.service.promote(f.root, request))
        assertEquals(listOf("openspec/changes/demo/specs/auth/spec.md", "openspec/changes/demo/specs/session/spec.md"), result.bindings.map { it.path })
        assertEquals("auth\n", f.change.resolve("specs/auth/spec.md").readText())
        assertFalse(result.recovered)
        assertEquals(PromotionPhase.FILES_APPLIED, f.receipt().phase)
        success(f.service.markStateRecorded(f.root, request.executionId))
        assertEquals(PromotionPhase.COMPLETE, f.receipt().phase)
    }

    @Test fun `validation failure leaves canonical files and authoring state untouched`() {
        val f = Fixture(); f.change.resolve("proposal.md").writeText("old")
        f.validate = { false }
        failure(FailureCode.ARTIFACT_VALIDATION_FAILED, f.service.promote(f.root, f.request(f.write("proposal.md", "new"))))
        assertEquals("old", f.change.resolve("proposal.md").readText())
        assertFalse(f.root.resolve(".sdd/runtime/promotions/exec-8.json").exists())
        assertEquals("state", f.state.readText())
    }

    @Test fun `replace and owned prior revision delete produce exact new bindings`() {
        val f = Fixture(); f.change.resolve("proposal.md").writeText("old"); f.change.resolve("obsolete.md").writeText("retire")
        val request = f.request(f.write("proposal.md", "new"), CandidateOperation(CandidateOperationType.DELETE, Path.of("obsolete.md"), null))
            .copy(previousBindings = listOf(ContentBinding("openspec/changes/demo/obsolete.md", ArtifactHash(hash("retire")))))
        val result = success(f.service.promote(f.root, request))
        assertEquals(listOf("openspec/changes/demo/proposal.md"), result.bindings.map { it.path })
        assertEquals(hash("new"), result.bindings.single().hash.value)
        assertFalse(f.change.resolve("obsolete.md").exists())
        val deletion = f.receipt().targets.first { it.path == "obsolete.md" }
        assertEquals("retire", f.root.resolve(deletion.backup!!).readText())
    }

    @Test fun `unmanaged delete traversal duplicates and undeclared target never publish`() {
        val cases = listOf(
            listOf(CandidateOperation(CandidateOperationType.DELETE, Path.of("proposal.md"), null)),
            listOf(CandidateOperation(CandidateOperationType.WRITE, Path.of("../escape.md"), Path.of("candidate/proposal.md"))),
            listOf(CandidateOperation(CandidateOperationType.WRITE, Path.of("proposal.md"), Path.of("../escape.md"))),
        )
        cases.forEach { operations -> val f = Fixture(); f.write("proposal.md", "new")
            failure(FailureCode.ROLE_OUTPUT_INVALID, f.service.promote(f.root, f.request(*operations.toTypedArray())))
            assertFalse(f.change.resolve("proposal.md").exists())
        }
        val f = Fixture(); val op = f.write("proposal.md", "new")
        failure(FailureCode.ROLE_OUTPUT_INVALID, f.service.promote(f.root, f.request(op, op)))
        failure(FailureCode.ROLE_OUTPUT_INVALID, f.service.promote(f.root, f.request(op).copy(allowedTargets = listOf(GeneratedTarget("design.md", false)))))
    }

    @Test fun `symlink ancestor leaf and candidate are refused without changing external bytes`() {
        for (kind in listOf("ancestor", "leaf", "candidate", "mirror")) {
            val f = Fixture(); val outside = createTempDirectory("promotion-outside"); outside.resolve("proposal.md").writeText("user")
            val op = f.write(if (kind == "ancestor") "nested/proposal.md" else "proposal.md", "new")
            when (kind) {
                "ancestor" -> Files.createSymbolicLink(f.change.resolve("nested"), outside)
                "leaf" -> Files.createSymbolicLink(f.change.resolve("proposal.md"), outside.resolve("proposal.md"))
                "candidate" -> { val p = f.execution.resolve(op.candidate!!); p.deleteExisting(); Files.createSymbolicLink(p, outside.resolve("proposal.md")) }
                "mirror" -> Files.createSymbolicLink(f.root.resolve("openspec/specs/link"), outside)
            }
            assertIs<SddResult.Failure>(f.service.promote(f.root, f.request(op)))
            assertEquals("user", outside.resolve("proposal.md").readText())
        }
    }

    @Test fun `file aggregate and operation count limits reject before publication`() {
        val f = Fixture()
        failure(FailureCode.ROLE_OUTPUT_INVALID, f.service.promote(f.root, f.request(f.write("large.md", "x".repeat(1_048_577)))))
        val g = Fixture(); val ops = (1..5).map { g.write("file$it.md", "x".repeat(1_048_576)) }
        failure(FailureCode.ROLE_OUTPUT_INVALID, g.service.promote(g.root, g.request(*ops.toTypedArray())))
        val h = Fixture(); val many = (1..129).map { h.write("file$it.md", "x") }
        failure(FailureCode.ROLE_OUTPUT_INVALID, h.service.promote(h.root, h.request(*many.toTypedArray())))
    }

    @Test fun `receipt only and first move interruptions resume deterministically without validation`() {
        for (applied in 0..1) {
            val f = Fixture(); val request = f.request(f.write("one.md", "one"), f.write("two.md", "two"))
            f.prepareInterrupted(request, applied)
            f.validate = { error("recovery must use the validated receipt") }
            val result = success(f.service.promote(f.root, request))
            assertTrue(result.recovered)
            assertEquals("one", f.change.resolve("one.md").readText()); assertEquals("two", f.change.resolve("two.md").readText())
            assertEquals("state", f.state.readText())
            assertEquals(PromotionPhase.FILES_APPLIED, f.receipt().phase)
            assertEquals(result, success(f.service.promote(f.root, request)))
            success(f.service.markStateRecorded(f.root, request.executionId))
            assertEquals(PromotionPhase.COMPLETE, f.receipt().phase)
        }
    }

    @Test fun `third party bytes and unexpected new target on resume are never overwritten`() {
        for (applied in 0..1) {
            val f = Fixture(); val request = f.request(f.write("one.md", "one"), f.write("two.md", "two")); f.prepareInterrupted(request, applied)
            f.change.resolve("two.md").writeText("user")
            failure(FailureCode.PROMOTION_CONFLICT, f.service.promote(f.root, request))
            assertEquals("user", f.change.resolve("two.md").readText())
            assertEquals(applied == 1, f.change.resolve("one.md").exists())
        }
    }

    @Test fun `corrupted backups and changed recovery request block without applying more files`() {
        val f = Fixture(); f.change.resolve("one.md").writeText("old")
        val request = f.request(f.write("one.md", "one")); f.prepareInterrupted(request, 0)
        f.root.resolve(f.receipt().targets.single().backup!!).writeText("corrupt")
        failure(FailureCode.PROMOTION_CONFLICT, f.service.promote(f.root, request))
        assertEquals("old", f.change.resolve("one.md").readText())
        val g = Fixture(); val r = g.request(g.write("one.md", "one")); g.prepareInterrupted(r, 0)
        failure(FailureCode.PROMOTION_CONFLICT, g.service.promote(g.root, r.copy(artifactIds = listOf(AuthoringArtifactId("design")))))
        assertFalse(g.change.resolve("one.md").exists())
    }

    @Test fun `external edit during validation is a conflict before any publication`() {
        val f = Fixture(); f.change.resolve("proposal.md").writeText("old")
        f.validate = { f.change.resolve("proposal.md").writeText("user"); true }
        failure(FailureCode.PROMOTION_CONFLICT, f.service.promote(f.root, f.request(f.write("proposal.md", "new"))))
        assertEquals("user", f.change.resolve("proposal.md").readText())
    }

    @Test fun `state recorded recovery completes and cleanup failure does not undo success`() {
        val f = Fixture(); val request = f.request(f.write("one.md", "one")); f.prepareInterrupted(request, 1)
        val store = FilePromotionStore()
        success(store.save(f.root, f.receipt().copy(phase = PromotionPhase.FILES_APPLIED)))
        success(store.save(f.root, f.receipt().copy(phase = PromotionPhase.STATE_RECORDED)))
        val mirror = f.root.resolve(".sdd/runtime/validation/exec-8"); mirror.createDirectories()
        val outside = createTempDirectory("cleanup-user"); outside.resolve("keep").writeText("keep")
        Files.createSymbolicLink(mirror.resolve("unsafe"), outside)
        success(f.service.markStateRecorded(f.root, request.executionId))
        assertEquals(PromotionPhase.COMPLETE, f.receipt().phase)
        assertEquals("keep", outside.resolve("keep").readText())
        assertTrue(success(f.service.promote(f.root, request)).recovered)
    }

    @Test fun `tampered receipt target cannot redirect an otherwise identical request`() {
        val f = Fixture(); val request = f.request(f.write("one.md", "one")); f.prepareInterrupted(request, 0)
        val receipt = f.root.resolve(".sdd/runtime/promotions/exec-8.json")
        receipt.writeText(receipt.readText().replace("\"path\":\"one.md\"", "\"path\":\"two.md\""))
        failure(FailureCode.PROMOTION_CONFLICT, f.service.promote(f.root, request))
        assertFalse(f.change.resolve("one.md").exists()); assertFalse(f.change.resolve("two.md").exists())
    }

    @Test fun `quoted or unknown receipt version blocks before publication`() {
        for (version in listOf("\"1\"", "2")) {
            val f = Fixture(); val request = f.request(f.write("one.md", "one")); f.prepareInterrupted(request, 0)
            val receipt = f.root.resolve(".sdd/runtime/promotions/exec-8.json")
            receipt.writeText(receipt.readText().replace("\"formatVersion\":1", "\"formatVersion\":$version"))
            assertIs<SddResult.Failure>(f.service.promote(f.root, request))
            assertFalse(f.change.resolve("one.md").exists())
        }
    }

    @Test fun `state recorded cannot precede file publication and receipt payload is immutable`() {
        val f = Fixture(); val request = f.request(f.write("one.md", "one")); f.prepareInterrupted(request, 0)
        failure(FailureCode.PROMOTION_CONFLICT, f.service.markStateRecorded(f.root, request.executionId))
        failure(FailureCode.PROMOTION_CONFLICT, FilePromotionStore().save(f.root, f.receipt().copy(changeId = "other")))
        failure(FailureCode.PROMOTION_CONFLICT, FilePromotionStore().save(f.root, f.receipt().copy(phase = PromotionPhase.COMPLETE)))
        assertEquals(PromotionPhase.PREPARED, f.receipt().phase)
    }

    @Test fun `partial revision retains verified unchanged files in its binding set`() {
        val f = Fixture(); f.change.resolve("one.md").writeText("old"); f.change.resolve("two.md").writeText("keep")
        val request = f.request(f.write("one.md", "new")).copy(previousBindings = listOf(
            ContentBinding("openspec/changes/demo/one.md", ArtifactHash(hash("old"))),
            ContentBinding("openspec/changes/demo/two.md", ArtifactHash(hash("keep"))),
        ))
        val result = success(f.service.promote(f.root, request))
        assertEquals(listOf("openspec/changes/demo/one.md", "openspec/changes/demo/two.md"), result.bindings.map { it.path })
        assertEquals(hash("keep"), result.bindings.last().hash.value)
        assertEquals("keep", f.change.resolve("two.md").readText())
        assertEquals(result.bindings, success(f.service.promote(f.root, request)).bindings)
        f.change.resolve("two.md").writeText("user")
        failure(FailureCode.PROMOTION_CONFLICT, f.service.markStateRecorded(f.root, request.executionId))
        assertEquals(PromotionPhase.FILES_APPLIED, f.receipt().phase)
    }

    @Test fun `stale unchanged prior binding blocks before writing the changed file`() {
        val f = Fixture(); f.change.resolve("two.md").writeText("user")
        val request = f.request(f.write("one.md", "new")).copy(previousBindings = listOf(
            ContentBinding("openspec/changes/demo/two.md", ArtifactHash(hash("keep"))),
        ))
        failure(FailureCode.PROMOTION_CONFLICT, f.service.promote(f.root, request))
        assertFalse(f.change.resolve("one.md").exists())
        assertEquals("user", f.change.resolve("two.md").readText())
    }

    @Test fun `immutable payload is never observable at its final name before complete`() {
        val root = createTempDirectory("atomic-payload")
        val target = root.resolve("new-0")
        val bytes = ByteArray(32 * 1024 * 1024) { 7 }
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        var partialObserved = false
        try {
            val written = executor.submit { PromotionFiles.immutable(root, target, bytes) }
            while (!written.isDone) {
                if (Files.exists(target) && Files.size(target) < bytes.size) partialObserved = true
                Thread.yield()
            }
            written.get(10, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(bytes.size.toLong(), Files.size(target))
            assertFalse(partialObserved, "a consumer observed a truncated final payload")
        } finally { executor.shutdownNow() }
    }

    @Test fun `orphan interrupted payload preparation does not poison an identical retry`() {
        for (prepared in listOf(false, true)) {
            val f = Fixture(); val request = f.request(f.write("one.md", "one"))
            val orphan = f.root.resolve(".sdd/runtime/promotions/.preparing/payload-interrupted.tmp")
            orphan.parent.createDirectories(); orphan.writeText("partial")
            if (prepared) f.prepareInterrupted(request, 0)
            val result = success(f.service.promote(f.root, request))
            assertEquals("one", f.change.resolve("one.md").readText())
            assertEquals(prepared, result.recovered)
            assertEquals("partial", orphan.readText())
        }
    }

    private class Fixture {
        val root = createTempDirectory("promotion-test")
        val change = root.resolve("openspec/changes/demo").createDirectories()
        val execution = root.resolve(".sdd/runtime/executions/exec-8").createDirectories()
        val state = root.resolve(".sdd/changes/demo/authoring-state.json").also { it.parent.createDirectories(); it.writeText("state") }
        var validate: (Path) -> Boolean = { true }
        private val cli = object : OpenSpecCli by FakeOpenSpecCli() {
            override fun validate(root: Path, changeId: ChangeId): SddResult<OpenSpecValidation> {
                assertEquals(ChangeId("demo"), changeId)
                assertTrue(root != this@Fixture.root)
                return SddResult.Success(OpenSpecValidation(validate(root), emptyList()))
            }
        }
        val service = ArtifactPromotionService(cli)
        init {
            root.resolve("openspec/config.yaml").writeText("config\n")
            root.resolve("openspec/specs/main/spec.md").also { it.parent.createDirectories(); it.writeText("main\n") }
            root.resolve("openspec/changes/other").createDirectories()
            change.resolve(".openspec.yaml").writeText("schema: spec-driven\n")
        }
        fun write(path: String, content: String): CandidateOperation {
            val relative = Path.of("candidate/$path")
            execution.resolve(relative).also { it.parent.createDirectories(); it.writeText(content) }
            return CandidateOperation(CandidateOperationType.WRITE, Path.of(path), relative)
        }
        fun request(vararg ops: CandidateOperation) = PromotionRequest(ExecutionId("exec-8"), ChangeId("demo"), listOf(AuthoringArtifactId("specs")), ops.toList(), listOf(GeneratedTarget("**", true)), emptyList())
        fun receipt() = success(FilePromotionStore().load(root, ExecutionId("exec-8")))!!
        fun prepareInterrupted(request: PromotionRequest, applied: Int) {
            val targets = request.operations.sortedBy { it.target.toString() }.mapIndexed { index, op ->
                val target = change.resolve(op.target)
                val old = if (target.exists()) target.readBytes() else null
                val new = op.candidate?.let { execution.resolve(it).readBytes() }
                val backup = old?.let { ".sdd/runtime/promotions/exec-8/backup-$index" }
                val staged = new?.let { ".sdd/runtime/promotions/exec-8/new-$index" }
                backup?.let { root.resolve(it).also { p -> p.parent.createDirectories(); p.writeBytes(old) } }
                staged?.let { root.resolve(it).also { p -> p.parent.createDirectories(); p.writeBytes(new) } }
                PromotionTargetJson(op.target.toString(), old?.let(::hashBytes), new?.let(::hashBytes), backup, staged)
            }
            val identity = promotionRequestHash(request, targets.map { it.path to it.newHash })
            success(FilePromotionStore().save(root, PromotionReceiptJson(executionId = request.executionId.value, changeId = request.changeId.value, requestHash = identity, targets = targets)))
            targets.take(applied).forEach { t -> val target = change.resolve(t.path); target.parent.createDirectories(); if (t.staged != null) target.writeBytes(root.resolve(t.staged).readBytes()) else target.deleteExisting() }
        }
    }
    companion object {
        private fun hash(value: String) = hashBytes(value.toByteArray())
        private fun hashBytes(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        private fun <T> success(result: SddResult<T>): T = (result as SddResult.Success).value
        private fun failure(code: FailureCode, result: SddResult<*>) { assertEquals(code, (result as SddResult.Failure).failure.code) }
    }
}
