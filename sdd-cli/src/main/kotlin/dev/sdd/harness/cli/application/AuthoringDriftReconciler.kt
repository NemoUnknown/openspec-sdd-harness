package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.PromotionFiles
import dev.sdd.harness.core.authoring.*
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.openspec.ChangeBundle
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal sealed interface DriftInspection {
    data object Clean : DriftInspection
    data class ValidExternalRevisions(val revisions: List<ArtifactRevision>) : DriftInspection
    data class Invalid(val failure: SddFailure) : DriftInspection
}

/** Inspects canonical files without writing to the repository. The caller holds the change lock for reconcile. */
internal class AuthoringDriftReconciler(
    private val openSpec: OpenSpecCli,
    private val store: FileAuthoringStore = FileAuthoringStore(),
) {
    fun inspect(root: Path, plan: AuthoringPlan, state: AuthoringState): SddResult<DriftInspection> {
        val directory = root.resolve("openspec/changes/${state.changeId.value}")
        val current = state.revisions.filter { it.disposition == RecordDisposition.CURRENT }
        if (current.isEmpty()) return SddResult.Success(DriftInspection.Clean)
        val files = try {
            PromotionFiles.checked(root, directory)
            if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) return invalid("OpenSpec change directory is missing")
            Files.walk(directory).use { walk -> walk.map { path ->
                    PromotionFiles.checked(root, path)
                    if (Files.isSymbolicLink(path)) error("OpenSpec change contains a link")
                    path
                }.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }
                .map { path ->
                    val relative = directory.relativize(path)
                    relative to ArtifactHash(authoringHash(PromotionFiles.bytes(root, path)))
                }.toList() }
        } catch (_: Exception) { return invalid("OpenSpec change contains an unsafe or unreadable path") }
        val revisions = mutableListOf<ArtifactRevision>()
        for (prior in current) {
            val node = plan.artifacts.singleOrNull { it.id == prior.artifactId }
                ?: return failure(FailureCode.STALE_CONFIGURATION, "Recorded artifact is absent from the current schema")
            val matched = files.filter { (relative, _) -> node.targets.any { target ->
                if (target.glob) FileSystems.getDefault().getPathMatcher("glob:${target.pattern}").matches(relative)
                else relative.toString().replace('\\', '/') == target.pattern
            } }.map { (relative, hash) -> ContentBinding(
                "openspec/changes/${state.changeId.value}/${relative.joinToString("/")}", hash,
            ) }.sortedBy { it.path }
            if (matched == prior.files) continue
            if (matched.isEmpty()) return invalid("Current ${prior.artifactId.value} artifact disappeared")
            revisions += ArtifactRevision(prior.artifactId, state.revisions.filter { it.artifactId == prior.artifactId }
                .maxOf { it.revision } + 1, matched, RevisionProducer.EXTERNAL_EDIT, null)
        }
        if (revisions.isEmpty()) return SddResult.Success(DriftInspection.Clean)
        val validation = validateDetached(root, state)
        if (validation is SddResult.Failure) return validation
        if (!(validation as SddResult.Success).value) return invalid("Manual OpenSpec edit failed validation")
        return SddResult.Success(DriftInspection.ValidExternalRevisions(revisions))
    }

    fun reconcile(root: Path, plan: AuthoringPlan, state: AuthoringState): SddResult<AuthoringState> =
        when (val inspection = inspect(root, plan, state)) {
            is SddResult.Failure -> inspection
            is SddResult.Success -> when (val drift = inspection.value) {
                DriftInspection.Clean -> SddResult.Success(state)
                is DriftInspection.Invalid -> SddResult.Failure(drift.failure)
                is DriftInspection.ValidExternalRevisions -> {
                    val invalidator = AuthoringInvalidator()
                    val updated = drift.revisions.sortedBy { revision ->
                        ancestorCount(plan, revision.artifactId)
                    }.fold(state) { current, revision ->
                        if (current.revisions.none { it.artifactId == revision.artifactId && it.disposition == RecordDisposition.CURRENT }) current
                        else invalidator.revise(plan, current, revision)
                    }
                    when (val saved = store.save(root, updated)) {
                        is SddResult.Failure -> saved
                        is SddResult.Success -> SddResult.Success(updated)
                    }
                }
            }
        }

    fun coversInputChanges(baseline: AuthoringFreshness, bundle: ChangeBundle, state: AuthoringState,
                           revisions: List<ArtifactRevision>): Boolean {
        val old = baseline.inputs.toMap()
        val now = bundle.artifacts.associate { it.path.joinToString("/") to it.hash.value }
        val changed = (old.keys + now.keys).filter { old[it] != now[it] }.toSet()
        val revisedIds = revisions.map { it.artifactId }.toSet()
        val prefix = "openspec/changes/${state.changeId.value}/"
        val owned = (state.revisions.filter { it.disposition == RecordDisposition.CURRENT && it.artifactId in revisedIds }
            .flatMap { it.files } + revisions.flatMap { it.files })
            .map { it.path.removePrefix(prefix) }.toSet()
        return changed.isNotEmpty() && changed.all { it in owned }
    }

    /** Reconciles manual files before an approval, answer, or submission evaluates its own transition. */
    fun reconcileCurrent(root: Path, plan: AuthoringPlan, state: AuthoringState,
                         changeSource: ChangeSource, revisionSource: RevisionSource): SddResult<AuthoringState> {
        val current = state.revisions.any { it.disposition == RecordDisposition.CURRENT }
        if (!current) return SddResult.Success(state)
        val freshness = AuthoringFreshnessStore()
        val baseline = when (val loaded = freshness.load(root, state.changeId)) {
            is SddResult.Failure -> return loaded
            is SddResult.Success -> loaded.value ?: return failure(FailureCode.APPROVAL_STALE, "Published freshness is unavailable")
        }
        val revision = when (val captured = revisionSource.capture(root)) {
            is SddResult.Failure -> return captured
            is SddResult.Success -> captured.value
        }
        val bundle = when (val loaded = changeSource.load(root, state.changeId)) {
            is SddResult.Failure -> return loaded
            is SddResult.Success -> loaded.value
        }
        val proposal = state.revisions.lastOrNull {
            it.artifactId == plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT
        }
        val executionId = proposal?.executionId ?: baseline.executionId
        if (baseline.matches(executionId, revision, bundle)) return SddResult.Success(state)
        val eligible = try { baseline.onlyChangeInputsDiffer(root, state.changeId, revision, bundle) }
            catch (_: Exception) { false }
        if (!eligible) return failure(FailureCode.APPROVAL_STALE, "Repository or OpenSpec inputs changed")
        when (val inspected = inspect(root, plan, state)) {
            is SddResult.Failure -> return inspected
            is SddResult.Success -> when (val found = inspected.value) {
                DriftInspection.Clean -> return failure(FailureCode.APPROVAL_STALE, "OpenSpec inputs changed outside recorded artifact targets")
                is DriftInspection.Invalid -> return SddResult.Failure(found.failure)
                is DriftInspection.ValidExternalRevisions -> if (!coversInputChanges(baseline, bundle, state, found.revisions))
                    return failure(FailureCode.APPROVAL_STALE, "OpenSpec inputs changed outside recorded artifact targets")
            }
        }
        val updated = when (val reconciled = reconcile(root, plan, state)) {
            is SddResult.Failure -> return reconciled
            is SddResult.Success -> reconciled.value
        }
        if (updated == state) return failure(FailureCode.APPROVAL_STALE, "OpenSpec inputs changed outside recorded artifact targets")
        when (val saved = freshness.save(root, state.changeId, freshness.capture(root, executionId, revision, bundle))) {
            is SddResult.Failure -> return saved
            is SddResult.Success -> Unit
        }
        return SddResult.Success(updated)
    }

    private fun validateDetached(root: Path, state: AuthoringState): SddResult<Boolean> {
        val mirror = Files.createTempDirectory("sdd-authoring-inspect-")
        return try {
            for (relative in listOf("openspec/config.yaml", "openspec/schemas", "openspec/specs", "openspec/changes/${state.changeId.value}")) {
                val source = root.resolve(relative)
                PromotionFiles.checked(root, source)
                if (!Files.exists(source, NOFOLLOW_LINKS)) continue
                Files.walk(source).use { paths -> paths.forEach { path ->
                    val destination = mirror.resolve(root.relativize(path))
                    if (Files.isDirectory(path, NOFOLLOW_LINKS)) Files.createDirectories(destination)
                    else {
                        Files.createDirectories(destination.parent)
                        Files.write(destination, PromotionFiles.bytes(root, path))
                    }
                } }
            }
            when (val result = openSpec.validate(mirror, state.changeId)) {
                is SddResult.Failure -> result
                is SddResult.Success -> SddResult.Success(result.value.valid)
            }
        } catch (_: Exception) { failure(FailureCode.ARTIFACT_VALIDATION_FAILED, "Could not validate manual OpenSpec edit") }
        finally { Files.walk(mirror).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) } }
    }

    private fun invalid(message: String): SddResult<DriftInspection> = SddResult.Success(
        DriftInspection.Invalid(SddFailure(FailureCode.ARTIFACT_VALIDATION_FAILED, message)))
    private fun failure(code: FailureCode, message: String): SddResult.Failure = SddResult.Failure(SddFailure(code, message))

    private fun ancestorCount(plan: AuthoringPlan, id: dev.sdd.harness.core.id.AuthoringArtifactId): Int {
        val byId = plan.artifacts.associateBy { it.id }
        val seen = mutableSetOf<dev.sdd.harness.core.id.AuthoringArtifactId>()
        fun visit(current: dev.sdd.harness.core.id.AuthoringArtifactId) {
            byId.getValue(current).requires.forEach { if (seen.add(it)) visit(it) }
        }
        visit(id)
        return seen.size
    }
}
