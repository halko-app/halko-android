// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

// Top-level build file. Module configuration lives in each module's build.gradle.kts.
// AGP 9 compiles Kotlin itself (built-in Kotlin); declaring the Kotlin plugins here
// aligns the Kotlin Gradle plugin version across the build.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.lint) apply false
}

// Android Lint also checks the plain Kotlin modules (providers, sync, core), so the app's lint run covers their
// network and storage code too (app/lint.xml).
subprojects {
    plugins.withId("org.jetbrains.kotlin.jvm") { apply(plugin = "com.android.lint") }
}
