package dev.sdd.harness.profile.spring

import dev.sdd.harness.profile.ChangeSummary
import dev.sdd.harness.profile.ConventionEvidence
import dev.sdd.harness.profile.EvidenceReference
import dev.sdd.harness.profile.ProjectDiscovery
import dev.sdd.harness.profile.ProjectExplorer
import dev.sdd.harness.profile.ProjectFact
import dev.sdd.harness.profile.ReuseCandidate
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText

public class JavaSpringProjectExplorer : ProjectExplorer {
    override fun explore(root: Path, change: ChangeSummary): ProjectDiscovery {
        val facts = mutableListOf<ProjectFact>()
        val gradleBuild = listOf(root.resolve("build.gradle.kts"), root.resolve("build.gradle"))
            .firstOrNull(Files::isRegularFile)
        if (gradleBuild != null) {
            val buildPath = relative(root, gradleBuild)
            val content = gradleBuild.readText()
            facts += ProjectFact("buildSystem", "GRADLE", buildPath)
            Regex("JavaLanguageVersion\\.of\\((\\d+)\\)").find(content)?.groupValues?.get(1)?.let {
                facts += ProjectFact("javaVersion", it, buildPath)
            }
            Regex("id\\(\"org\\.springframework\\.boot\"\\)\\s*version\\s*\"([^\"]+)\"")
                .find(content)?.groupValues?.get(1)?.let {
                    facts += ProjectFact("springBootVersion", it, buildPath)
                }
            Regex("(?:implementation|testImplementation)\\(\"([^\"]+)\"\\)")
                .findAll(content)
                .forEach { facts += ProjectFact("dependency", it.groupValues[1], buildPath) }
        }

        val sources = Files.walk(root).use { paths ->
            paths.filter { Files.isRegularFile(it) && (it.toString().endsWith(".java") || it.toString().endsWith(".kt")) }
                .sorted()
                .map { SourceEvidence(it, relative(root, it), it.readText()) }
                .toList()
        }

        val conventions = listOfNotNull(
            convention("controller", "Controllers use @RestController", sources, "@RestController"),
            convention("exception-handling", "Global exception mapping uses controller advice", sources, "@RestControllerAdvice", "@ControllerAdvice"),
            convention("service", "Services use @Service", sources, "@Service"),
            convention("testing", "Controller tests use @WebMvcTest", sources, "@WebMvcTest"),
        ).sortedBy { it.category }

        val reuseCandidates = sources
            .filter { hasAnnotation(it.content, "@RestControllerAdvice") || hasAnnotation(it.content, "@ControllerAdvice") }
            .map {
                ReuseCandidate(
                    component = it.path.nameWithoutExtension,
                    reason = "Existing global exception mapping should be reused",
                    evidencePath = it.relativePath,
                )
            }

        val changeWords = change.text.lowercase().split(Regex("\\W+")).filter { it.length >= 4 }.toSet()
        val analogous = sources
            .filter { source -> changeWords.any { word -> word in source.path.nameWithoutExtension.lowercase() } }
            .map { EvidenceReference(it.relativePath, "Name overlaps the requested change") }

        return ProjectDiscovery(facts, conventions, analogous, reuseCandidates, emptyList())
    }

    private fun convention(
        category: String,
        description: String,
        sources: List<SourceEvidence>,
        vararg markers: String,
    ): ConventionEvidence? {
        val evidence = sources.filter { source -> markers.any { hasAnnotation(source.content, it) } }.map { it.relativePath }
        return if (evidence.isEmpty()) null else ConventionEvidence(category, description, evidence)
    }

    private fun hasAnnotation(content: String, annotation: String): Boolean =
        Regex("(?m)^\\s*${Regex.escape(annotation)}\\b").containsMatchIn(content)

    private fun relative(root: Path, path: Path): String = root.toAbsolutePath().normalize()
        .relativize(path.toAbsolutePath().normalize())
        .joinToString("/")

    private data class SourceEvidence(val path: Path, val relativePath: String, val content: String)
}
