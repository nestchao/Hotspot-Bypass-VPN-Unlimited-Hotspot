plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// The released APKs are signed with the project's release key. The release
// workflow decodes it to a file and sets ANDROID_KEYSTORE_PATH, the passwords
// and the alias. Without it, both builds use this computer's debug key, so a
// local or pull request build can still be installed for testing.
val projectKeystore: String? = System.getenv("ANDROID_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.example.hotspot_bypass_vpn"
    compileSdk = 35

    defaultConfig {
        // Changed from com.example.hotspot_bypass_vpn in 6.2.0: app stores such
        // as IzzyOnDroid and F-Droid need an ID of the project's own. The
        // Kotlin package (namespace) stays the same.
        applicationId = "io.github.nestchao.hotspotbypass"
        minSdk = 24
        targetSdk = 35
        versionCode = 5
        versionName = "6.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64"))
        }
    }

    signingConfigs {
        if (projectKeystore != null) {
            create("project") {
                storeFile = file(projectKeystore)
                val storePass = System.getenv("ANDROID_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() } ?: "android"
                storePassword = storePass
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "androiddebugkey"
                // A PKCS12 keystore (keytool's default) uses one password for both.
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: storePass
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (projectKeystore != null) {
                signingConfig = signingConfigs.getByName("project")
            }
        }
        release {
            // The published APK. Not debuggable, and R8 removes unused code
            // (most of material-icons-extended), which keeps the APK small.
            signingConfig = if (projectKeystore != null) {
                signingConfigs.getByName("project")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            // Store tun2socks (about 12 MB per CPU type) compressed in the APK.
            // Uncompressed, the four copies alone made the APK over 48 MB.
            useLegacyPackaging = true
        }
    }

    dependenciesInfo {
        // Leave out the dependency block that only Google Play can read;
        // IzzyOnDroid and F-Droid ask apps not to include it.
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)

    // OkHttp for SOCKS proxy support
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Local AAR library - tun2socks
    implementation(files("libs/tun2socks-1.0.4.aar"))

    val composeBom = platform("androidx.compose:compose-bom:2024.02.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.compose.material:material-icons-extended")
}
