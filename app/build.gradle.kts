import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// The released APKs are signed with the project's own key. The release
// workflow decodes it to a file and sets ANDROID_KEYSTORE_PATH. Without it,
// both build types use this computer's own debug key.
val projectKeystore: String? = System.getenv("ANDROID_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }

// The app compares its own version with the newest release on GitHub.
val versionFile = Properties().apply { file("version.properties").inputStream().use(::load) }
val appVersion: String = versionFile.getProperty("versionName")
val appCode: Int = versionFile.getProperty("versionCode").toInt()

// -Pfdroid builds the version for F-Droid: an ID of its own, the VPN engine built by engine/build.sh,
// no question to GitHub about new versions, and no signature, because F-Droid signs it.
val fdroid = project.hasProperty("fdroid")

android {
    namespace = "com.example.hotspot_bypass_vpn"
    compileSdk = 35

    defaultConfig {
        applicationId = if (fdroid) "io.github.nestchao.hotspotbypass" else "com.example.hotspot_bypass_vpn"
        minSdk = 24
        targetSdk = 35
        // 6.1.3 becomes 60103. Android only installs an update when this did not go down.
        versionCode = appCode
        require(appCode == appVersion.split('.').let { (major, minor, patch) -> major.toInt() * 10_000 + minor.toInt() * 100 + patch.toInt() }) { "version.properties: the name and the code do not match" }
        versionName = appVersion
        buildConfigField("boolean", "FDROID", "$fdroid")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64"))
        }
    }

    signingConfigs {
        if (projectKeystore != null) {
            create("project") {
                storeFile = file(projectKeystore)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: "android"
            }
        }
    }

    buildTypes {
        getByName("debug") {
            // -PscreensCopy makes a copy that installs next to the real app, to look at ScreensActivity.
            if (project.hasProperty("screensCopy")) applicationIdSuffix = ".screens"
            if (projectKeystore != null) {
                signingConfig = signingConfigs.getByName("project")
            }
        }
        release {
            // The published APK is this build: unlike a debug build it is not debuggable.
            signingConfig = if (fdroid) null else signingConfigs.getByName(if (projectKeystore != null) "project" else "debug")
            // Leaves out code and pictures that nothing uses, most of them from the libraries.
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
        buildConfig = true
    }

    // A list of the libraries that only Google can read.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // The VPN engine is 12 MB for each processor type. Compressed, the download is less than half as big.
    packaging {
        jniLibs.useLegacyPackaging = true
    }

    // -PperPhoneType also builds a smaller APK for each processor type. Without it there is only
    // app-release.apk, which works on all of them.
    if (project.hasProperty("perPhoneType")) {
        splits {
            abi {
                isEnable = true
                reset()
                include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
                isUniversalApk = true
            }
        }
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

    // The VPN engine, tun2socks
    implementation(files(if (fdroid) "libs/engine.aar" else "libs/tun2socks-1.0.4.aar"))

    val composeBom = platform("androidx.compose:compose-bom:2024.02.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.compose.material:material-icons-extended")
}
