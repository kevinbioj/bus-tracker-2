import java.util.Properties

plugins {
	id("com.android.application")
	id("org.jetbrains.kotlin.plugin.compose")
	id("org.jetbrains.kotlin.plugin.serialization")
}

// Hors du dépôt : qui détient cette clé peut publier des mises à jour de l'app.
val releaseKey = File(System.getProperty("user.home"), ".android/bus-tracker/release.properties")

// Hors du dépôt aussi : voir le README.
val localProperties = Properties().apply {
	rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
	namespace = "fr.kevinbioj.bustracker"
	compileSdk {
		version = release(37) { minorApiLevel = 2 }
	}

	defaultConfig {
		applicationId = "fr.kevinbioj.bustracker"
		minSdk = 29
		targetSdk = 37
		versionCode = 27
		versionName = "0.3"
		// Téléphones et émulateurs actuels ; les autres architectures doubleraient la taille de l'app.
		ndk.abiFilters += listOf("arm64-v8a", "x86_64")
		// Pas en Debug : les essais fausseraient les mesures.
		buildConfigField("String", "POSTHOG_KEY", "\"\"")
	}

	signingConfigs {
		if (releaseKey.exists()) {
			create("release") {
				val key = Properties().apply { releaseKey.inputStream().use(::load) }
				storeFile = releaseKey.resolveSibling(key.getProperty("storeFile"))
				storePassword = key.getProperty("storePassword")
				keyAlias = key.getProperty("keyAlias")
				keyPassword = key.getProperty("storePassword")
			}
		}
	}

	buildTypes {
		release {
			buildConfigField("String", "POSTHOG_KEY", "\"${localProperties.getProperty("posthog.key", "")}\"")
			isMinifyEnabled = true
			isShrinkResources = true
			proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
			// Sans la clé, l'app se compile et s'installe quand même, mais l'APK n'est pas à distribuer : Android
			// refuserait la mise à jour suivante, signée autrement.
			signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
		}
	}

	buildFeatures {
		buildConfig = true
		compose = true
	}

	androidResources {
		localeFilters += listOf("fr", "en", "de")
		generateLocaleConfig = true
	}

	testOptions.unitTests.isReturnDefaultValues = true

	// Styles de carte et polices de girouette sont ceux de la version web.
	sourceSets.getByName("main").assets.directories.addAll(
		listOf("../../client/public/map-styles", "../../client/src/fonts/girouette"),
	)
}

dependencies {
	implementation(platform("androidx.compose:compose-bom:2026.12.00"))
	implementation("androidx.compose.foundation:foundation")
	// Des milliers de pictogrammes, dont R8 ne garde que ceux de `ui/Symbols.kt`.
	implementation("androidx.compose.material:material-icons-extended:1.7.8")
	implementation("androidx.compose.material3:material3")
	implementation("androidx.activity:activity-compose:1.13.1")
	implementation("androidx.core:core-ktx:1.20.0")
	implementation("com.posthog:posthog-android:4.6.0")
	implementation("com.squareup.okhttp3:okhttp:5.5.1")
	implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
	implementation("org.maplibre.gl:android-sdk:13.8.1")
	testImplementation("junit:junit:4.13.2")
}
