import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "app.smsorganizer"
    compileSdk = 36 // Bump compileSdk/targetSdk to whatever Play currently requires for new releases.

    defaultConfig {
        applicationId = "app.smsorganizer.lite"
        buildConfigField("boolean", "READ_ONLY_MODE", "false"); buildConfigField("boolean", "REMOTE_AI", "false"); buildConfigField("boolean", "ON_DEVICE_AI", "false"); buildConfigField("boolean", "IOS_STYLE", "false")
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

    // A fixed debug key, so every CI build is signed the same way and installs OVER the previous one.
    // (A random key per build is what causes "App not installed" when an older build is already on the phone.)
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore"); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }

    // Real release key. Supplied by CI secrets (or local env / gradle properties); without it the build falls back to the fixed debug key above.
    // A real key matters on phones with strict scanners (Samsung Auto Blocker etc.), which distrust the public Android debug certificate.
    val releaseKeystore = (findProperty("RELEASE_KEYSTORE_FILE") as String?) ?: System.getenv("RELEASE_KEYSTORE_FILE")
    val hasReleaseKey = !releaseKeystore.isNullOrBlank() && file(releaseKeystore).exists()
    if (hasReleaseKey) {
        signingConfigs.create("release") {
            storeFile = file(releaseKeystore!!)
            storePassword = (findProperty("RELEASE_STORE_PASSWORD") as String?) ?: System.getenv("RELEASE_STORE_PASSWORD")
            keyAlias = (findProperty("RELEASE_KEY_ALIAS") as String?) ?: System.getenv("RELEASE_KEY_ALIAS")
            keyPassword = (findProperty("RELEASE_KEY_PASSWORD") as String?) ?: System.getenv("RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            // Installable release build: not debuggable, optimized. Signed with the real release key when one is provided.
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
            isMinifyEnabled = false   // R8 is untested against the on-device AI (JNI) library, so it stays off for now
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.11.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.work:work-runtime-ktx:2.10.5")

    // On-device LLM runtime (the engine behind Google AI Edge Gallery). Runs fully offline with a model file you import.
    // Pinned (0.20.1 is built with Kotlin 2.4 metadata, hence the Kotlin 2.4 toolchain). Never use "latest.release": it broke the build once.

    testImplementation("junit:junit:4.13.2")
    // Deliberately absent: any networking, analytics or crash-reporting SDK.
}
