// SPDX-License-Identifier: GPL-3.0-or-later

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.0.21"
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

application {
    mainClass.set("com.phosphor.webmock.WebMockupsKt")
}

dependencies {
    implementation(project(":layout-engine"))
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
}
