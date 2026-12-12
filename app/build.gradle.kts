// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/*
 * Versions come from the release tag (vMAJOR.MINOR.PATCH[-beta.N]) via HALKO_VERSION, set by the
 * release workflow. versionCode is derived so every release installs over the previous one:
 * 1.2.3-beta.4 -> 1020304, 1.2.3 -> 1020399 (a stable release sorts after its betas).
 */
val halkoVersion: String = System.getenv("HALKO_VERSION")?.removePrefix("v") ?: "0.1.0-dev"
val halkoVersionCode: Int = run {
    val core = halkoVersion.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val beta = Regex("beta\\.(\\d+)").find(halkoVersion)?.groupValues?.get(1)?.toIntOrNull()
    val base = core.getOrElse(0) { 0 } * 10_000 + core.getOrElse(1) { 0 } * 100 + core.getOrElse(2) { 0 }
    (base * 100 + (beta ?: 99)).coerceAtLeast(1)
}

/** Release signing from CI secrets; release builds are unsigned locally when they're absent. */
val releaseKeystore: String? = System.getenv("HALKO_KEYSTORE_FILE")

/** From the environment or the untracked local.properties; empty when neither has it. */
fun clientId(name: String): String {
    val local = Properties()
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(local::load)
    return (System.getenv(name) ?: local.getProperty(name)).orEmpty().filter { it.isLetterOrDigit() || it == '-' || it == '_' }
}

android {
    namespace = "tv.halko.app"
    // 37.1: Compose 1.13 needs the minor platform release.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    // Security checks fail the build (lint.xml) and cover the library modules too; older findings of other kinds are
    // in lint-baseline.xml, so only new errors fail it (new warnings are reported).
    lint {
        lintConfig = file("lint.xml")
        baseline = file("lint-baseline.xml")
        checkDependencies = true
        abortOnError = true
    }

    defaultConfig {
        applicationId = "tv.halko.app"
        minSdk = 28
        targetSdk = 36
        versionCode = halkoVersionCode
        versionName = halkoVersion
        // Where the in-app updater looks for releases (owner/repo on GitHub).
        buildConfigField("String", "UPDATE_REPO", "\"${System.getenv("HALKO_UPDATE_REPO") ?: "halko-app/halko-android"}\"")
        // The public client IDs of Halko's registrations with the tracking services, when the build is given them;
        // without one, it can be entered in Settings.
        buildConfigField("String", "TRAKT_CLIENT_ID", "\"${clientId("HALKO_TRAKT_CLIENT_ID")}\"")
        buildConfigField("String", "SIMKL_CLIENT_ID", "\"${clientId("HALKO_SIMKL_CLIENT_ID")}\"")
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("HALKO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("HALKO_KEY_ALIAS")
                keyPassword = System.getenv("HALKO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // searchable.xml can't use ${applicationId}: the launcher search authority per build type.
        debug {
            applicationIdSuffix = ".debug"
            resValue("string", "search_authority", "tv.halko.app.debug.search")
        }
        release {
            resValue("string", "search_authority", "tv.halko.app.search")
            // R8 shrinks the app's code (most of the APK's size before this); keep rules in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
        // Release settings (R8, not debuggable) under the debug app's id and debug key, so it installs over a debug
        // build and keeps its data: for measuring start-up as users get it.
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            resValue("string", "search_authority", "tv.halko.app.debug.search")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // One APK per processor type (the FFmpeg decoders are ~14 MB of native code each), plus a universal APK for
    // people who don't know theirs. The in-app updater installs the APK for the device's own ABI. ARM only: x86 and x86_64 TV boxes and phones are rare,
    // Chromebooks that translate ARM install the ARM builds, and each extra type grows the universal APK by ~9 MB.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    // Compress the FFmpeg libraries inside the APK (they're unpacked on install). Stored uncompressed they'd add
    // ~40 MB to every download and in-app update.
    // The universal APK would otherwise also carry the libraries' x86 and x86_64 builds (about 12 MB), which the
    // ARM-only choice above is meant to leave out.
    packaging {
        jniLibs {
            useLegacyPackaging = true
            excludes += setOf("lib/x86/**", "lib/x86_64/**")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    // The Android Gradle plugin adds a Compose preview task to every Compose module, and that task can't be created
    // unless unit tests see Android resources. IDEs that list every task (the VS Code Gradle sync) fail without this.
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // The audio tests touch the FFmpeg library, which asks Java to load a native library it can't find on a
            // computer. Java 24 and later warn about that each time; the tests expect the failure, so say it is allowed.
            all { it.jvmArgs("--enable-native-access=ALL-UNNAMED") }
        }
    }
}

// The same task is added to the release variant, so it needs unit tests too.
androidComponents {
    beforeVariants(selector().withBuildType("release")) {
        (it as com.android.build.api.variant.HasUnitTestBuilder).enableUnitTest = true
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:provider-api"))
    implementation(project(":provider:plex"))
    implementation(project(":provider:jellyfin"))
    implementation(project(":provider:silo"))
    implementation(project(":provider:iptv"))
    implementation(project(":sync:mdblist"))
    implementation(project(":sync:trakt"))
    implementation(project(":sync:simkl"))
    implementation(project(":discover"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.tv.material)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.nextlib.media3ext)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.tvprovider)
    implementation(libs.nanohttpd)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.sqlite.jdbc)
}

// THIRD-PARTY-NOTICES.txt lists the exact version of every library the release ships. Compared with what Gradle resolves,
// so a library added or moved by an update can't slip past the notices (`./gradlew :app:checkNoticeVersions`, run by CI).
// The release classpath exists only once the Android plugin has made its variants: looked up when the task needs it.
val noticeVersionsRoot = provider { configurations.getByName("releaseRuntimeClasspath") }.flatMap { it.incoming.resolutionResult.rootComponent }
val noticesFile = rootProject.layout.projectDirectory.file("THIRD-PARTY-NOTICES.txt")
tasks.register("checkNoticeVersions") {
    description = "Checks THIRD-PARTY-NOTICES.txt's exact versions against the release's resolved libraries."
    inputs.file(noticesFile)
    val root = noticeVersionsRoot
    val notices = noticesFile
    doLast {
        val shipped = sortedSetOf<String>()
        val seen = mutableSetOf<org.gradle.api.artifacts.result.ResolvedComponentResult>()
        val queue = ArrayDeque(listOf(root.get()))
        while (queue.isNotEmpty()) {
            val c = queue.removeFirst()
            if (!seen.add(c)) continue
            (c.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier)
                // NextLib has its own entry with its native libraries; `scripts/third_party.py check` checks its version.
                ?.takeUnless { it.group == "io.github.anilbeesetti" }
                ?.let { shipped += "${it.group}:${it.module}:${it.version}" }
            c.dependencies.filterIsInstance<org.gradle.api.artifacts.result.ResolvedDependencyResult>().forEach { queue += it.selected }
        }
        val line = Regex("""^  ([\w.-]+:[\w.-]+:[\w.+-]+)$""")
        val listed = notices.asFile.readText().substringAfter("\nExact versions\n").lineSequence()
            .mapNotNull { line.find(it)?.groupValues?.get(1) }.toSortedSet()
        val missing = shipped - listed
        val stale = listed - shipped
        if (missing.isNotEmpty() || stale.isNotEmpty()) {
            throw GradleException(
                "THIRD-PARTY-NOTICES.txt › Exact versions doesn't match the release:\n" +
                    missing.joinToString("") { "  shipped, not listed: $it\n" } +
                    stale.joinToString("") { "  listed, not shipped: $it\n" },
            )
        }
    }
}
