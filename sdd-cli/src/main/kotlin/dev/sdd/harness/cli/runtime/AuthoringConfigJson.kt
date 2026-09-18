package dev.sdd.harness.cli.runtime

import kotlinx.serialization.Serializable

@Serializable
internal data class AuthoringConfigJson(
    val formatVersion: Int,
    val schemas: Map<String, SemanticMappingJson>,
)

@Serializable
internal data class SemanticMappingJson(
    val proposal: String,
    val requirements: List<String>,
    val design: List<String>,
    val tasks: String,
)
