// SPDX-License-Identifier: GPL-3.0-or-later

plugins {
    kotlin("multiplatform") version "2.0.21"
}

kotlin {
    js(IR) {
        moduleName = "phosphor-core"
        browser {
            commonWebpackConfig {
                outputFileName = "phosphor-core.js"
            }
        }
        binaries.library()
        useEsModules()
        generateTypeScriptDefinitions()
    }
    sourceSets {
        val jsMain by getting {
            kotlin.srcDir(rootDir.resolve("../../skin-format/src/main/kotlin"))
            kotlin.srcDir(rootDir.resolve("../../layout-engine/src/main/kotlin"))
            kotlin.srcDir(rootDir.resolve("../../playback-core/src/main/kotlin"))
            kotlin.srcDir(rootDir.resolve("src/jsMain/kotlin"))
            kotlin.exclude("**/SkinArchiveReader.kt")
            kotlin.exclude("**/GlyphFold.kt")
            kotlin.exclude("**/GraphicEq.kt")
            kotlin.exclude("**/PcmAnalyzer.kt")
            kotlin.exclude("**/SkinSelection.kt")
            kotlin.exclude("**/ArtworkCache.kt")
            kotlin.exclude("**/AutoCatalog.kt")
            kotlin.exclude("**/BytePump.kt")
            kotlin.exclude("**/PhoneLibrary.kt")
            kotlin.exclude("**/M3uPlaylist.kt")
            kotlin.exclude("**/PaperRoute.kt")
        }
    }
}
