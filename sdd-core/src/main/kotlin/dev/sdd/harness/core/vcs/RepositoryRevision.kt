package dev.sdd.harness.core.vcs

public data class RepositoryRevision(
    val commitId: String,
    val changedPaths: List<String>,
    val snapshotHash: String,
)
