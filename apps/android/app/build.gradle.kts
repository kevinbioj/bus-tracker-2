plugins {
	id("com.android.application")
	id("org.jetbrains.kotlin.plugin.compose")
	id("org.jetbrains.kotlin.plugin.serialization")
}

android {
	namespace = "fr.kevinbioj.bustracker"
	compileSdk {
		version = release(37) { minorApiLevel = 2 }
	}

	defaultConfig {
		applicationId = "fr.kevinbioj.bustracker"
		// Le flou des surfaces vitrées (`RenderEffect`) date d'Android 12.
		minSdk = 31
		targetSdk = 37
		versionCode = 1
		versionName = "0.1"
		// Téléphones et émulateurs actuels ; les autres architectures doubleraient la taille de l'app.
		ndk.abiFilters += listOf("arm64-v8a", "x86_64")
	}

	buildTypes {
		release {
			isMinifyEnabled = true
			isShrinkResources = true
			proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
			// Prototype installé à la main : la clé de développement suffit.
			signingConfig = signingConfigs.getByName("debug")
		}
	}

	buildFeatures {
		buildConfig = true
		compose = true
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
	implementation("androidx.compose.material3:material3")
	implementation("androidx.compose.material:material-icons-extended:1.7.8")
	implementation("androidx.activity:activity-compose:1.13.1")
	implementation("androidx.core:core-ktx:1.20.0")
	implementation("com.squareup.okhttp3:okhttp:5.5.1")
	implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
	implementation("org.maplibre.gl:android-sdk:13.8.1")
	testImplementation("junit:junit:4.13.2")
}
