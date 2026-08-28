package dev.sdd.harness.profile.spring

import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.profile.ChangeSummary
import dev.sdd.harness.profile.ProjectFact
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JavaSpringProjectExplorerTest {
    @Test
    fun `discovers declared versions conventions and reuse candidates`() {
        val root = createTempDirectory("sdd-spring-profile")
        root.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("org.springframework.boot") version "3.5.1"
            }
            java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }
            dependencies {
                implementation("org.springframework.boot:spring-boot-starter-web")
                testImplementation("org.testcontainers:junit-jupiter:1.21.3")
            }
            """.trimIndent(),
        )
        writeSource(root, "src/main/java/example/PaymentController.java", "@RestController class PaymentController {}")
        writeSource(root, "src/main/java/example/PaymentService.java", "@Service class PaymentService {}")
        writeSource(root, "src/main/java/example/GlobalExceptionHandler.java", "@RestControllerAdvice class GlobalExceptionHandler {}")
        writeSource(root, "src/test/java/example/PaymentControllerTest.java", "@WebMvcTest(PaymentController.class) class PaymentControllerTest {}")

        val discovery = JavaSpringProjectExplorer().explore(
            root,
            ChangeSummary(ChangeId("payment-limit"), "Add payment limit validation"),
        )

        assertTrue(ProjectFact("buildSystem", "GRADLE", "build.gradle.kts") in discovery.facts)
        assertTrue(ProjectFact("javaVersion", "21", "build.gradle.kts") in discovery.facts)
        assertTrue(ProjectFact("springBootVersion", "3.5.1", "build.gradle.kts") in discovery.facts)
        assertTrue(ProjectFact("dependency", "org.springframework.boot:spring-boot-starter-web", "build.gradle.kts") in discovery.facts)
        assertTrue(ProjectFact("dependency", "org.testcontainers:junit-jupiter:1.21.3", "build.gradle.kts") in discovery.facts)
        assertEquals(listOf("controller", "exception-handling", "service", "testing"), discovery.conventions.map { it.category })
        assertEquals("GlobalExceptionHandler", discovery.reuseCandidates.single().component)
        assertEquals("src/main/java/example/GlobalExceptionHandler.java", discovery.reuseCandidates.single().evidencePath)
    }

    @Test
    fun `does not infer Spring conventions from comments`() {
        val root = createTempDirectory("sdd-plain-java-profile")
        root.resolve("build.gradle.kts").writeText("plugins { java }")
        writeSource(
            root,
            "src/main/java/example/PlainHandler.java",
            "// @RestController must not be used here\nclass PlainHandler {}",
        )

        val discovery = JavaSpringProjectExplorer().explore(
            root,
            ChangeSummary(ChangeId("plain-change"), "Change a plain Java handler"),
        )

        assertTrue(discovery.facts.none { it.name == "springBootVersion" })
        assertTrue(discovery.conventions.isEmpty())
        assertTrue(discovery.reuseCandidates.isEmpty())
    }

    private fun writeSource(root: java.nio.file.Path, relativePath: String, content: String) {
        val target = root.resolve(relativePath)
        target.parent.createDirectories()
        target.writeText(content)
    }
}
