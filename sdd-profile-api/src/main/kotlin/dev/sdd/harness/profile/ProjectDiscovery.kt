package dev.sdd.harness.profile

import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Path

public interface ProjectExplorer {
    public fun explore(root: Path, change: ChangeSummary): ProjectDiscovery
}

public data class ChangeSummary(
    val id: ChangeId,
    val text: String,
)

public data class ProjectDiscovery(
    val facts: List<ProjectFact>,
    val conventions: List<ConventionEvidence>,
    val analogousImplementations: List<EvidenceReference>,
    val reuseCandidates: List<ReuseCandidate>,
    val userIntentGaps: List<String>,
)

public data class ProjectFact(val name: String, val value: String, val evidencePath: String)
public data class ConventionEvidence(val category: String, val description: String, val evidencePaths: List<String>)
public data class EvidenceReference(val path: String, val reason: String)
public data class ReuseCandidate(val component: String, val reason: String, val evidencePath: String)

