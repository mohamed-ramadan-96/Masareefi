plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "com.mohamedramadan.masareefi"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.mohamedramadan.masareefi"
        minSdk = 24
        targetSdk = 36
        versionCode = 15
        versionName = "0.2.13"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }


    // Permanent signing key so every version installs over the previous one
    // and keeps the user's data. The keystore itself is never committed:
    // locally it lives in ../.android-toolchain, in CI it comes from env.
    val keystoreFile = System.getenv("MASAREEFI_KEYSTORE")?.let { file(it) }
        ?: rootProject.file("../.android-toolchain/masareefi-signing.jks")
    val keystorePassword = System.getenv("MASAREEFI_KEYSTORE_PASSWORD")
        ?: rootProject.file("../.android-toolchain/masareefi-signing-password.txt")
            .takeIf { it.exists() }?.readText()?.trim()
    signingConfigs {
        if (keystoreFile.exists() && !keystorePassword.isNullOrBlank()) {
            create("masareefi") {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = "masareefi"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("masareefi")?.let { signingConfig = it }
        }
        release {
            signingConfigs.findByName("masareefi")?.let { signingConfig = it }
            // Optimized build: the debug build felt heavy (20-30fps feel on a
            // 60Hz screen), so releases ship minified/shrunk.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.core:core-ktx:1.17.0")
    // Applies the baseline profiles shipped inside AndroidX/Compose AARs,
    // which cuts startup and first-scroll jank.
    implementation("androidx.profileinstaller:profileinstaller:1.4.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    kapt("androidx.room:room-compiler:2.8.3")

    // Google Drive backup (Identity Authorization API, drive.file scope)
    // and the daily automatic backup worker, same as Medical Rep Manager.
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    // Fingerprint lock with device-credential (PIN/pattern) fallback.
    implementation("androidx.biometric:biometric:1.1.0")

    testImplementation("junit:junit:4.13.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
