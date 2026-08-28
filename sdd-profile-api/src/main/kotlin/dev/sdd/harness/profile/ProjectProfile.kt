package dev.sdd.harness.profile

import dev.sdd.harness.core.id.CommandId

public interface ProjectProfile {
    public val id: String
    public val commands: Map<CommandId, NamedCommand>
}

public data class NamedCommand(
    val executable: String,
    val arguments: List<String>,
)

