plugins {
    application
    alias(libs.plugins.kotlin.serialization)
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
