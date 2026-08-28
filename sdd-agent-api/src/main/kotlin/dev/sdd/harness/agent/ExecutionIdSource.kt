package dev.sdd.harness.agent

import dev.sdd.harness.core.id.ExecutionId

public fun interface ExecutionIdSource {
    public fun next(): ExecutionId
}

