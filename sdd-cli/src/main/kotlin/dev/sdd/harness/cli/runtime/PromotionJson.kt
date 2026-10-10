package dev.sdd.harness.cli.runtime

import kotlinx.serialization.Serializable

@Serializable
internal enum class PromotionPhase { PREPARED, FILES_APPLIED, STATE_RECORDED, COMPLETE }

@Serializable
internal data class PromotionTargetJson(
    val path: String,
    val oldHash: String?,
    val newHash: String?,
    val backup: String?,
    val staged: String?,
)

@Serializable
internal data class PromotionBindingJson(val path: String, val hash: String)

@Serializable
internal data class PromotionReceiptJson(
    val formatVersion: Int = 1,
    val executionId: String,
    val changeId: String,
    val requestHash: String,
    val targets: List<PromotionTargetJson>,
    val retainedBindings: List<PromotionBindingJson> = emptyList(),
    val phase: PromotionPhase = PromotionPhase.PREPARED,
)
