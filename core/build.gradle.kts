plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

tasks.processResources {
    from(rootProject.layout.projectDirectory.file("presets/ru_default.json")) {
        into("subsplit/presets")
    }
}

dependencies {
    // On Android org.json is part of the platform, so it is not pulled into the runtime
    compileOnly("org.json:json:20250517")
    testImplementation("org.json:json:20250517")
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    // For the end-to-end test: path to the Linux Xray binary (the test is skipped when it is not set)
    systemProperty("xray.bin", System.getenv("XRAY_BIN") ?: "")
    systemProperty("fixtures", System.getenv("FIXTURES") ?: "")
    systemProperty("e2e.base", System.getenv("E2E_BASE") ?: "")
    systemProperty("xray.assets", System.getenv("XRAY_ASSETS") ?: "")
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
