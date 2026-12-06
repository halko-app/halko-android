# Copyright (C) 2026 OdinHex and the Halko contributors
# SPDX-License-Identifier: GPL-3.0-or-later
# Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

# Release shrinking (R8). Libraries ship their own rules (Media3, OkHttp, Coil, kotlinx.serialization,
# DataStore); these cover what they can't know about.

# FFmpeg decoders: native code looks up these classes and members by name.
-keep class io.github.anilbeesetti.nextlib.** { *; }

# kotlinx.serialization: keep generated serializers for our @Serializable models (belt and braces on top of
# the library's own rules, since provider DTOs are decoded by reflection-free but name-sensitive serializers).
-keepclassmembers @kotlinx.serialization.Serializable class tv.halko.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class tv.halko.app.**$$serializer { *; }

# NanoHTTPD (web configuration) has no reflection, but keep its public API readable in crash traces.
-keepnames class fi.iki.elonen.** { *; }

# Readable stack traces in crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
