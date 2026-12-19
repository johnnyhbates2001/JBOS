import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)       // Compose compiler (ships with Kotlin 2.x)
    alias(libs.plugins.kotlin.serialization) // type-safe navigation routes are @Serializable
}

// Release signing reads a local, git-ignored keystore.properties (see docs/signing.md).
// If it is missing, release builds are simply left unsigned; debug builds always work.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

android {
    namespace = "dev.jbos.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.jbos.tv"
        // API 25 = Android 7.1 (Fire OS 6). Fire TV Stick 2nd gen and newer meet this;
        // current sticks run Fire OS 7/8 (Android 9/11).
        minSdk = 25
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Lets the debug build sit next to a release build on the same Fire TV.
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "JBOS Debug")
        }
        release {
            resValue("string", "app_name", "JBOS")
            // Shrinking (R8) is off for now: the app is sideloaded, so size matters little, and
            // R8 needs keep-rules for Retrofit/serialization that we'd rather add deliberately later.
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true // java.time on API 25
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // Robolectric runs Android/Compose UI tests on the plain JVM (no emulator needed).
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/previous-compilation-data.bin")
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core:data"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3) // only for TextField and progress indicators
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.tv.material)       // TV components: focus scale, tabs, cards
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    // Writes the Baseline Profile (src/main/baseline-prof.txt) on first launch, so sideloaded
    // release builds get pre-compiled without the Play Store. See docs/architecture.md.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    coreLibraryDesugaring(libs.desugar.jdk.libs)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // UI tests: D-pad focus behaviour and screenshots, via Robolectric.
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.runtime) // tests seed the Room cache directly
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
