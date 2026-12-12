package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.authoring.ApprovalDecision
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.authoring.DecisionValue
import dev.sdd.harness.core.delivery.DeliveryStartReceipt
import dev.sdd.harness.core.delivery.DeliveryState
import dev.sdd.harness.core.delivery.DeliveryTask
import dev.sdd.harness.core.id.ApprovalId
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.vcs.RepositoryRevision
import java.security.MessageDigest
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class DeliveryStateJson(
    val formatVersion: Int,
    val changeId: String,
    val receiptHash: String,
)

@Serializable
internal data class DeliveryReceiptJson(
    val formatVersion: Int,
    val changeId: String,
    val approvals: List<ApprovalDecisionJson>,
    val approvedTaskBindings: List<ContentBindingJson>,
    val approvedTasks: List<DeliveryTaskJson>,
    val schemaGraphHash: String,
    val repository: DeliveryRepositoryJson,
)

@Serializable
internal data class DeliveryTaskJson(val id: String, val description: String, val done: Boolean)

@Serializable
internal data class DeliveryRepositoryJson(
    val commitId: String,
    val changedPaths: List<String>,
    val snapshotHash: String,
)

internal object DeliveryJson {
    val json = Json {
        encodeDefaults = true
        prettyPrint = true
        ignoreUnknownKeys = false
        isLenient = false
    }

    fun encode(receipt: DeliveryStartReceipt): ByteArray =
        (json.encodeToString(receipt.toJson()) + "\n").encodeToByteArray()

    fun encode(state: DeliveryState): ByteArray =
        (json.encodeToString(state.toJson()) + "\n").encodeToByteArray()

    fun hash(receipt: DeliveryStartReceipt): ArtifactHash = ArtifactHash(
        MessageDigest.getInstance("SHA-256").digest(encode(receipt)).joinToString("") { "%02x".format(it) },
    )

    fun DeliveryReceiptJson.toReceipt() = DeliveryStartReceipt(
        formatVersion = formatVersion,
        changeId = ChangeId(changeId),
        approvals = approvals.map { approval ->
            ApprovalDecision(
                ApprovalId(approval.checkpoint),
                approval.subject.map { ContentBinding(it.path, ArtifactHash(it.hash)) },
                DecisionValue.entries.single { it.name == approval.value },
                approval.feedback,
                Instant.parse(approval.decidedAt),
            )
        },
        approvedTaskBindings = approvedTaskBindings.map { ContentBinding(it.path, ArtifactHash(it.hash)) },
        approvedTasks = approvedTasks.map { DeliveryTask(it.id, it.description, it.done) },
        schemaGraphHash = ArtifactHash(schemaGraphHash),
        repository = RepositoryRevision(repository.commitId, repository.changedPaths, repository.snapshotHash),
    )

    fun DeliveryStateJson.toState() = DeliveryState(ChangeId(changeId), ArtifactHash(receiptHash), formatVersion)

    private fun DeliveryStartReceipt.toJson() = DeliveryReceiptJson(
        formatVersion = formatVersion,
        changeId = changeId.value,
        approvals = approvals.map { approval ->
            ApprovalDecisionJson(
                approval.checkpoint.value,
                approval.subject.map { ContentBindingJson(it.path, it.hash.value) },
                approval.value.name,
                approval.feedback,
                approval.decidedAt.toString(),
            )
        },
        approvedTaskBindings = approvedTaskBindings.map { ContentBindingJson(it.path, it.hash.value) },
        approvedTasks = approvedTasks.map { DeliveryTaskJson(it.id, it.description, it.done) },
        schemaGraphHash = schemaGraphHash.value,
        repository = DeliveryRepositoryJson(repository.commitId, repository.changedPaths, repository.snapshotHash),
    )

    private fun DeliveryState.toJson() = DeliveryStateJson(formatVersion, changeId.value, receiptHash.value)
}
