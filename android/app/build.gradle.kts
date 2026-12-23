import java.util.Properties
import javax.inject.Inject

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

// versionCode = number of commits in the current branch's history. It grows with every commit,
// so a newer build always installs over an older one (Android refuses downgrades). Falls back to
// 1 if git isn't available.
val gitCommitCount: Int = runCatching {
    providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
        .standardOutput.asText.get().trim().toInt()
}.getOrDefault(1)

android {
    lint {
        // AndroidX's LiveData check crashes lint on this Kotlin version (IncompatibleClassChangeError
        // in NonNullableMutableLiveDataDetector). JBOS has no LiveData, so the check has nothing to do.
        disable += "NullSafeMutableLiveData"
        // Compose's newer checks crash this lint version the same way (FrequentlyChangingValueDetector,
        // RememberInCompositionDetector): off until AGP moves up.
        disable += listOf("FrequentlyChangingValue", "RememberInComposition", "AutoboxingStateCreation", "AutoboxingStateValueProperty")
    }
    namespace = "dev.jbos.tv"
    compileSdk = 35

    // local.properties (git-ignored): the owner's TMDB key and Trakt client ids.
    lateinit var localProps: Properties
    defaultConfig {
        applicationId = "dev.jbos.tv"
        // API 25 = Android 7.1 (Fire OS 6). Fire TV Stick 2nd gen and newer meet this;
        // current sticks run Fire OS 7/8 (Android 9/11).
        minSdk = 25
        targetSdk = 34
        versionCode = gitCommitCount
        // Bump by hand for notable releases. Settings → About shows "versionName (versionCode)".
        versionName = "0.2.0"
        // The owner's TMDB key for film genres (TODO 43), from the git-ignored local.properties
        // ("tmdb.apiKey=…"). Empty means no TMDB lookups.
        localProps = Properties().apply {
            rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
        }
        buildConfigField("String", "TMDB_API_KEY", "\"" + localProps.getProperty("tmdb.apiKey", "").trim() + "\"")
        // The owner's OpenSubtitles API key ("opensubtitles.apiKey=…"), for subtitles a stream lacks. Empty: none.
        buildConfigField("String", "OPENSUBTITLES_API_KEY", "\"" + localProps.getProperty("opensubtitles.apiKey", "").trim() + "\"")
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
            resValue("string", "app_name", "JBOS Test")
            // Trakt (TODO 26): JBOS Test uses the owner's development Trakt app ("trakt.dev.clientId=…").
            buildConfigField("String", "TRAKT_CLIENT_ID", "\"" + localProps.getProperty("trakt.dev.clientId", "").trim() + "\"")
        }
        release {
            resValue("string", "app_name", "JBOS")
            // A production Trakt app ("trakt.clientId=…") if there is one, else the development app:
            // Trakt suggests staying on development for a handful of users. Empty means no Trakt.
            val traktId = localProps.getProperty("trakt.clientId", "").trim().ifEmpty { localProps.getProperty("trakt.dev.clientId", "").trim() }
            buildConfigField("String", "TRAKT_CLIENT_ID", "\"" + traktId + "\"")
            // R8: shrinks and optimises the code. For Compose this matters on the Stick: it strips
            // the composition tracing checks from every UI call and inlines a great deal, and
            // smaller code means less for Android 7 to interpret or compile. The libraries ship
            // their own rules; JBOS's are in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // Release code under JBOS Test's name and debug key: installs over JBOS Test (keeping its login
        // and catalog) so performance can be measured and driven on the TV without touching JBOS.
        // ./gradlew deployBench
        create("bench") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "JBOS Test")
            buildConfigField("String", "TRAKT_CLIENT_ID", "\"" + localProps.getProperty("trakt.dev.clientId", "").trim() + "\"")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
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
    // The nightly background sync (item 16).
    implementation(libs.androidx.work.runtime)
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
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.room.runtime) // tests seed the Room cache directly
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

/**
 * Installs the release build on the connected Fire TV and compiles it with its Baseline Profile
 * straight away, so the first launch after an update is already smooth. Without this, Fire OS
 * only compiles the app later, while the device is idle.
 *
 *   ./gradlew deployRelease
 *
 * With more than one device connected, pick one first: set ANDROID_SERIAL=192.168.1.240:5555.
 */
abstract class CompileOnDeviceTask : DefaultTask() {
    @get:Inject abstract val execOps: ExecOperations
    @get:InputFile abstract val adb: RegularFileProperty
    @get:Input abstract val applicationId: Property<String>

    @TaskAction
    fun compile() {
        val pkg = applicationId.get()
        fun adb(vararg args: String) {
            execOps.exec { commandLine(adb.get().asFile.absolutePath, *args) }
        }
        // Ask profileinstaller to write the profile now (normally it waits for the first launch).
        adb("shell", "am", "broadcast", "-a", "androidx.profileinstaller.action.INSTALL_PROFILE",
            "-n", "$pkg/androidx.profileinstaller.ProfileInstallReceiver")
        adb("shell", "cmd", "package", "compile", "-f", "-m", "speed-profile", pkg)
        logger.lifecycle("Installed and compiled $pkg.")
    }
}

tasks.register<CompileOnDeviceTask>("deployRelease") {
    group = "install"
    description = "Installs the release build on the connected device and pre-compiles it."
    dependsOn("installRelease")
    adb.set(androidComponents.sdkComponents.adb)
    applicationId.set(android.defaultConfig.applicationId)
}

tasks.register<CompileOnDeviceTask>("deployBench") {
    group = "install"
    description = "Installs the bench build (release code as JBOS Test) and pre-compiles it."
    dependsOn("installBench")
    adb.set(androidComponents.sdkComponents.adb)
    applicationId.set(android.defaultConfig.applicationId + ".debug")
}
