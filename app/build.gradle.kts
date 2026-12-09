plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Versioning: CI passes the workflow run number, so every published build has a higher
// versionCode than the last one (required for in-app updates). Local builds stay at 1.
val upikVersionCode = System.getenv("UPIK_VERSION_CODE")?.toIntOrNull() ?: 1
val upikVersionName = System.getenv("UPIK_VERSION_NAME") ?: "0.1.0-local"

// Stable signing key: CI decrypts signing/upik-release.jks.gpg with the
// UPIK_SIGNING_PASSPHRASE secret. Without it the release build falls back to the
// per-machine debug key, and such builds cannot update an installed stable build.
val upikKeystore = System.getenv("UPIK_KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.isFile }
val upikKeystorePassword = System.getenv("UPIK_KEYSTORE_PASSWORD")
val stableSigned = upikKeystore != null && !upikKeystorePassword.isNullOrEmpty()

android {
    namespace = "com.yuchoi.upik"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yuchoi.upik"
        minSdk = 29
        targetSdk = 35
        versionCode = upikVersionCode
        versionName = upikVersionName

        // Galaxy phones are arm64; shipping one ABI keeps ONNX Runtime's native library small.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        buildConfigField("String", "UPDATE_REPO", "\"yuchoi-bb/UPIK\"")
        buildConfigField("boolean", "STABLE_SIGNED", stableSigned.toString())
    }

    signingConfigs {
        if (stableSigned) {
            create("upik") {
                storeFile = upikKeystore
                storePassword = upikKeystorePassword
                keyAlias = "upik"
                keyPassword = upikKeystorePassword
            }
        }
    }

    buildTypes {
        release {
            // Personal sideload build: optimized (non-debuggable). R8 shrinking removes unused
            // code (mostly the Material icon set) so each update download stays small.
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (stableSigned) {
                signingConfigs.getByName("upik")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // Compress native libraries in the APK: smaller update downloads.
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.onnxruntime.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    // Android's org.json is a stub in local unit tests; use the real implementation there.
    testImplementation(libs.json)
}
