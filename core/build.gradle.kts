import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}

dependencies {
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)
    runtimeOnly(libs.slf4j.nop)

    testImplementation(libs.junit)
    testImplementation(libs.ktor.client.cio)
    testImplementation(libs.ktor.client.websockets)
}

// Runs the game server on this PC, so it can be played in browser tabs without a phone.
tasks.register<JavaExec>("runServer") {
    group = "application"
    description = "Hosts a game on this PC at http://localhost:8080"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass = "com.tpa.snakewars.core.DesktopServerKt"
    args(layout.projectDirectory.file("records.json").asFile.path)
}
