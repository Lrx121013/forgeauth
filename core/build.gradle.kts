plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    // Model.kt 的 VaultRepository.observe() 用到 Flow；契约要求补此依赖（不改既有版本）
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit.jupiter)
    // Gradle 9.x 需显式提供 launcher（骨架缺陷修补，非版本变更）
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("passed", "failed", "skipped") }
}
