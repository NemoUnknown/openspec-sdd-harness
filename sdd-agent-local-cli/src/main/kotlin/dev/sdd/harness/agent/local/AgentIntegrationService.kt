package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AgentId
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.security.MessageDigest

public class AgentIntegrationService internal constructor(
    private val providers: List<AgentProjectIntegrationProvider>,
    private val detector: AgentCliDetector,
    private val files: IntegrationFileAccess,
) : AgentIntegrationOperations {
    public companion object {
        public fun builtIn(): AgentIntegrationService = AgentIntegrationService(
            BuiltInAgentProviders.all(),
            AgentCliDetector(),
            ContainedIntegrationFiles(),
        )

        private val MANIFEST_PATH: Path = Path.of(".sdd/agent-integration.json")
        private val SHA_256: Regex = Regex("[0-9a-f]{64}")
    }

    override fun initialize(root: Path, force: Boolean): SddResult<AgentIntegrationReport> {
        val existing = when (val inspected = inspectExisting(root)) {
            is SddResult.Failure -> return inspected
            is SddResult.Success -> inspected.value
        }
        val detections = providers.associateWith(detector::detect)
        val providersById = providers.associateBy { it.id }
        val availableProviders = if (force && existing.verified != null) emptyList() else {
            detections.filterValues { it.status == AgentCliDetectionStatus.AVAILABLE }.keys
        }
        val configuredProviders = (existing.configuredProviderIds.map { id ->
            providersById.getValue(id)
        } + availableProviders)
            .distinctBy { it.id }
            .sortedBy { it.id.value }
        if (configuredProviders.isEmpty()) {
            return SddResult.Failure(
                SddFailure(FailureCode.NO_SUPPORTED_AGENT_FOUND, "no supported local agent CLI was detected"),
            )
        }

        val plan = AgentIntegrationPlan.create(command = "sdd", configuredProviders = configuredProviders)
        val priorContents = when (val read = readPlanFiles(root, plan)) {
            is SddResult.Failure -> return read
            is SddResult.Success -> read.value
        }
        if (!sameContent(priorContents.getValue(MANIFEST_PATH), existing.manifestContent)) {
            return integrationConflict("integration manifest changed during initialization")
        }
        for (file in plan.files) {
            val prior = priorContents.getValue(file.relativePath) ?: continue
            if (prior.contentEquals(file.content)) continue
            val recordedHash = existing.verified?.recordedHashes?.get(file.relativePath)
            val ownedGenerated = recordedHash != null && sha256(prior) == recordedHash
            val isManifest = file.relativePath == MANIFEST_PATH && existing.verified != null
            val authorized = when {
                force && existing.verified != null -> recordedHash != null || isManifest
                !force -> ownedGenerated || isManifest
                else -> true
            }
            if (!authorized) {
                return integrationConflict("integration target already differs: ${file.relativePath}")
            }
        }

        val changedFiles = plan.files
            .filter { file -> priorContents.getValue(file.relativePath)?.contentEquals(file.content) != true }
            .map { it.relativePath }
        for (file in plan.files.filter { it.relativePath != MANIFEST_PATH }) {
            when (val installed = files.install(
                root,
                file.relativePath,
                file.content,
                priorContents.getValue(file.relativePath),
            )) {
                is SddResult.Failure -> return installed
                is SddResult.Success -> Unit
            }
        }
        val manifest = plan.files.single { it.relativePath == MANIFEST_PATH }
        when (val installed = files.install(
            root,
            manifest.relativePath,
            manifest.content,
            existing.manifestContent,
        )) {
            is SddResult.Failure -> return installed
            is SddResult.Success -> Unit
        }
        return SddResult.Success(
            report(plan, detections, configuredProviders.map { it.id }.toSet(), changedFiles, emptyList(), null),
        )
    }

    override fun check(root: Path): SddResult<AgentIntegrationReport> {
        val inspection = when (val inspected = inspect(root)) {
            is SddResult.Failure -> return inspected
            is SddResult.Success -> inspected.value
        }
        if (inspection.drift.isNotEmpty()) {
            return integrationDrift("integration drift detected: ${inspection.drift.joinToString()}")
        }
        val detections = providers.associateWith(detector::detect)
        return SddResult.Success(
            report(
                inspection.plan,
                detections,
                inspection.configuredProviderIds,
                emptyList(),
                emptyList(),
                "sdd init --check",
            ),
        )
    }

    override fun doctor(root: Path): SddResult<AgentIntegrationReport> {
        val inspection = when (val inspected = inspect(root)) {
            is SddResult.Failure -> return inspected
            is SddResult.Success -> inspected.value
        }
        val detections = providers.associateWith(detector::detect)
        val correctiveCommand = when {
            inspection.missingManifest -> "sdd init"
            inspection.drift.isNotEmpty() -> "sdd init --force"
            else -> "sdd init --check"
        }
        return SddResult.Success(
            report(
                inspection.plan,
                detections,
                inspection.configuredProviderIds,
                emptyList(),
                inspection.drift,
                correctiveCommand,
            ),
        )
    }

    private fun inspectExisting(root: Path): SddResult<ExistingIntegration> = when (
        val manifest = files.readContained(root, MANIFEST_PATH)
    ) {
        is SddResult.Failure -> manifest
        is SddResult.Success -> {
            val bytes = manifest.value
            if (bytes == null) {
                SddResult.Success(ExistingIntegration(emptySet(), null, null))
            } else {
                when (val verified = verifyManifest(bytes)) {
                    is SddResult.Failure -> verified
                    is SddResult.Success -> SddResult.Success(
                        ExistingIntegration(verified.value.configuredProviderIds, verified.value, bytes),
                    )
                }
            }
        }
    }

    private fun inspect(root: Path): SddResult<IntegrationInspection> = when (
        val manifest = files.readContained(root, MANIFEST_PATH)
    ) {
        is SddResult.Failure -> manifest
        is SddResult.Success -> {
            val bytes = manifest.value
            if (bytes == null) {
                SddResult.Success(
                    IntegrationInspection(
                        plan = null,
                        configuredProviderIds = emptySet(),
                        drift = listOf(MANIFEST_PATH),
                        missingManifest = true,
                    ),
                )
            } else {
                when (val verified = verifyManifest(bytes)) {
                    is SddResult.Failure -> verified
                    is SddResult.Success -> {
                        val drift = when (val read = readPlanFiles(root, verified.value.plan)) {
                            is SddResult.Failure -> return read
                            is SddResult.Success -> verified.value.plan.files.filter { it.relativePath != MANIFEST_PATH }
                                .filter { file ->
                                    val existing = read.value.getValue(file.relativePath)
                                    val matchesCurrent = existing?.contentEquals(file.content) == true
                                    val matchesRecorded = existing != null &&
                                        sha256(existing) == verified.value.recordedHashes[file.relativePath]
                                    !matchesCurrent || !matchesRecorded
                                }
                                .map { it.relativePath }
                        }
                        SddResult.Success(
                            IntegrationInspection(
                                plan = verified.value.plan,
                                configuredProviderIds = verified.value.configuredProviderIds,
                                drift = drift,
                                missingManifest = false,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun verifyManifest(bytes: ByteArray): SddResult<VerifiedIntegration> {
        val manifest = runCatching { AgentIntegrationJson.decodeManifest(bytes) }.getOrElse {
            return integrationDataFailure("could not decode integration manifest")
        }
        if (manifest.formatVersion != 1) {
            return integrationDataFailure("integration manifest has an unsupported formatVersion")
        }
        if (manifest.generatorVersion != "1" || manifest.command != "sdd" || manifest.maxActionsPerInvocation != 10) {
            return integrationDataFailure("integration manifest has unsupported generator metadata")
        }
        when (val contractPath = validateManifestPath(manifest.contract.path)) {
            is SddResult.Failure -> return contractPath
            is SddResult.Success -> Unit
        }
        if (!isSha256(manifest.contract.sha256)) return integrationDataFailure("integration manifest has an invalid sha256")

        if (manifest.providers.any { it.id.isBlank() }) {
            return integrationDataFailure("integration manifest contains an invalid provider id")
        }
        val providerIds = manifest.providers.map { AgentId(it.id) }
        if (providerIds != providerIds.sortedBy { it.value } || providerIds.distinct().size != providerIds.size) {
            return integrationDataFailure("integration manifest provider IDs must be sorted and unique")
        }
        val providersById = providers.associateBy { it.id }
        val configuredProviders = manifest.providers.map { provider ->
            if (provider.projectionVersion != "1") {
                return integrationDataFailure("integration manifest has an unsupported projection version")
            }
            val paths = provider.files.map { file ->
                when (val validated = validateManifestPath(file.path)) {
                    is SddResult.Failure -> return validated
                    is SddResult.Success -> Unit
                }
                if (!isSha256(file.sha256)) return integrationDataFailure("integration manifest has an invalid sha256")
                file.path
            }
            if (paths != paths.sorted() || paths.distinct().size != paths.size) {
                return integrationDataFailure("integration manifest file paths must be sorted and unique")
            }
            providersById[AgentId(provider.id)]
                ?: return integrationDataFailure("integration manifest names an unsupported provider")
        }
        val plan = AgentIntegrationPlan.create("sdd", configuredProviders)
        val expectedManifest = AgentIntegrationJson.decodeManifest(plan.manifestBytes)
        if (!sameOwnership(manifest, expectedManifest)) {
            return integrationDataFailure("integration manifest ownership does not match the generated plan")
        }
        val recordedHashes = buildMap {
            put(Path.of(manifest.contract.path), manifest.contract.sha256)
            manifest.providers.forEach { provider ->
                provider.files.forEach { file -> put(Path.of(file.path), file.sha256) }
            }
        }
        return SddResult.Success(VerifiedIntegration(plan, providerIds.toSet(), recordedHashes))
    }

    private fun sameOwnership(
        recorded: AgentIntegrationManifestJson,
        current: AgentIntegrationManifestJson,
    ): Boolean =
        recorded.contract.path == current.contract.path &&
            recorded.providers.map { it.id } == current.providers.map { it.id } &&
            recorded.providers.zip(current.providers).all { (old, new) ->
                old.projectionVersion == new.projectionVersion && old.files.map { it.path } == new.files.map { it.path }
            }

    private fun validateManifestPath(value: String): SddResult<Unit> {
        val path = try {
            Path.of(value)
        } catch (_: InvalidPathException) {
            return integrationDataFailure("integration manifest path is invalid")
        }
        if (path.isAbsolute) return integrationDataFailure("integration manifest path must be relative")
        if (path.any { it.toString() == ".." }) {
            return integrationDataFailure("integration manifest path escapes the repository")
        }
        val normalized = path.normalize()
        if (normalized.startsWith("..")) return integrationDataFailure("integration manifest path escapes the repository")
        if (portablePath(normalized) != value) {
            return integrationDataFailure("integration manifest path must be normalized")
        }
        return SddResult.Success(Unit)
    }

    private fun readPlanFiles(root: Path, plan: AgentIntegrationPlan): SddResult<Map<Path, ByteArray?>> {
        val contents = linkedMapOf<Path, ByteArray?>()
        for (file in plan.files) {
            when (val read = files.readContained(root, file.relativePath)) {
                is SddResult.Failure -> return read
                is SddResult.Success -> contents[file.relativePath] = read.value
            }
        }
        return SddResult.Success(contents)
    }

    private fun report(
        plan: AgentIntegrationPlan?,
        detections: Map<AgentProjectIntegrationProvider, AgentCliDetection>,
        configuredProviderIds: Set<AgentId>,
        changedFiles: List<Path>,
        drift: List<Path>,
        correctiveCommand: String?,
    ): AgentIntegrationReport {
        val harnessCommandPath = detector.locateOnPath(listOf("sdd"))
        return AgentIntegrationReport(
            formatVersion = 1,
            generatorVersion = "1",
            harnessCommandStatus = if (harnessCommandPath == null) {
                HarnessCommandStatus.MISSING_FROM_PATH
            } else {
                HarnessCommandStatus.AVAILABLE_FROM_PATH
            },
            harnessCommandPath = harnessCommandPath,
            providers = detections.entries
                .sortedBy { it.key.id.value }
                .map { (provider, detection) ->
                    AgentProviderReport(
                        id = provider.id,
                        configured = provider.id in configuredProviderIds,
                        detectionStatus = detection.status,
                        version = detection.version,
                    )
                },
            ownedFiles = plan?.files?.map { it.relativePath } ?: emptyList(),
            changedFiles = changedFiles,
            drift = drift,
            correctiveCommand = correctiveCommand,
        )
    }

    private fun isSha256(value: String): Boolean = SHA_256.matches(value)

    private fun sameContent(first: ByteArray?, second: ByteArray?): Boolean =
        if (first == null || second == null) first == null && second == null else first.contentEquals(second)

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { "%02x".format(it) }

    private fun integrationConflict(message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(FailureCode.INTEGRATION_CONFLICT, message))

    private fun integrationDrift(message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(FailureCode.INTEGRATION_DRIFT, message))

    private fun integrationDataFailure(message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(FailureCode.INTEGRATION_DATA_INVALID, message))

    private data class ExistingIntegration(
        val configuredProviderIds: Set<AgentId>,
        val verified: VerifiedIntegration?,
        val manifestContent: ByteArray?,
    )

    private data class VerifiedIntegration(
        val plan: AgentIntegrationPlan,
        val configuredProviderIds: Set<AgentId>,
        val recordedHashes: Map<Path, String>,
    )

    private data class IntegrationInspection(
        val plan: AgentIntegrationPlan?,
        val configuredProviderIds: Set<AgentId>,
        val drift: List<Path>,
        val missingManifest: Boolean,
    )

}
