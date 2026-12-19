// Android library: everything that touches device storage (Room, DataStore, Keystore) and
// orchestrates the Xtream client. The UI depends on the repositories here, never on Retrofit/Room.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp) // KSP = Kotlin annotation processor; Room generates its DAO code with it.
}

android {
    namespace = "dev.jbos.data"
    compileSdk = 35

    defaultConfig {
        minSdk = 25
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Lets us use java.time on API 25 (Fire TV Stick 1st/2nd gen run Android 5.1–7.1).
        isCoreLibraryDesugaringEnabled = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

ksp {
    // Room writes a JSON snapshot of each schema version here; commit them so migrations can be tested.
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    api(project(":core:xtream"))
    api(project(":core:domain"))

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit4)
}
