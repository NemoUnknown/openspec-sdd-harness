plugins {
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    implementation(project(":sdd-agent-api"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":sdd-testkit"))
}
