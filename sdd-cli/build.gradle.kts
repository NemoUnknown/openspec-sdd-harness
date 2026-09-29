plugins {
    application
    alias(libs.plugins.kotlin.serialization)
}

tasks.named<org.gradle.api.tasks.testing.Test>("test") {
    useJUnitPlatform { excludeTags("openspec-compatibility") }
}

tasks.register<org.gradle.api.tasks.testing.Test>("openspecCompatibilityTest") {
    description = "Runs the opt-in sdd start contract against OpenSpec CLI 1.13.2"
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
    implementation(project(":sdd-agent-generic"))
    implementation(project(":sdd-agent-local-cli"))
    implementation(project(":sdd-openspec"))
    implementation(project(":sdd-vcs-git"))
    implementation(project(":sdd-profile-api"))
    implementation(project(":sdd-profile-java-spring"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":sdd-testkit"))
}

application {
    applicationName = "sdd"
    mainClass = "dev.sdd.harness.cli.MainKt"
}

distributions {
    main {
        distributionBaseName = "sdd-cli"
    }
}
