// SPDX-License-Identifier: GPL-3.0-or-later

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id("org.jetbrains.kotlin.jvm") version "2.0.21"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

// Separate build so a machine without the Android SDK can still paint mockups.
// It reuses skin-format and layout-engine; it is not included from the app settings.
rootProject.name = "phosphor-web-mock"

include(":skin-format")
project(":skin-format").projectDir = file("../../skin-format")

include(":layout-engine")
project(":layout-engine").projectDir = file("../../layout-engine")
