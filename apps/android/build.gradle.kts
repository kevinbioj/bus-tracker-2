plugins {
	id("com.android.application") version "9.5.3" apply false
	id("org.jetbrains.kotlin.android") version "2.5.0" apply false
	id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
	id("org.jetbrains.kotlin.plugin.serialization") version "2.5.0" apply false
}

// Hors du dépôt : Biome analyserait les artefacts de compilation.
val outputs = File(System.getProperty("java.io.tmpdir"), "bus-tracker-android")
layout.buildDirectory = outputs.resolve("root")
subprojects { layout.buildDirectory = outputs.resolve(name) }
