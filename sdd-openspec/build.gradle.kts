plugins {
    alias(libs.plugins.kotlin.serialization)
}

tasks.named<org.gradle.api.tasks.testing.Test>("test") {
    useJUnitPlatform { excludeTags("openspec-compatibility") }
}

tasks.register<org.gradle.api.tasks.testing.Test>("openspecCompatibilityTest") {
    description = "Runs the opt-in contract against OpenSpec CLI 1.13.2"
    group = "verification"
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform { includeTags("openspec-compatibility") }
}

dependencies {
    implementation(project(":sdd-core"))
    implementation(project(":sdd-agent-api"))
    implementation(libs.kotlinx.serialization.json)
}
