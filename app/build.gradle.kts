plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing comes from CI secrets (see SIGNING.md). Without them the
// release build is signed with the debug key, which is fine for testing only.
val keystoreFile = System.getenv("CP_KEYSTORE_FILE")

android {
    namespace = "com.completeprivacy"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.completeprivacy"
        minSdk = 33 // Android 13
        targetSdk = 35
        // CI sets these with tools/version.py: every push raises the patch number,
        // [minor] or [major] in a commit message raises the others.
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("VERSION_NAME") ?: "0.0.0-local"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystoreFile != null) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("CP_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CP_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "completeprivacy"
                keyPassword = System.getenv("CP_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
                    ?: System.getenv("CP_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystoreFile != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        error += setOf(
            "AllowBackup", "ExportedReceiver", "ExportedService", "UnspecifiedImmutableFlag",
            "MutableImplicitPendingIntent", "UnsafeIntentLaunch", "UnspecifiedRegisterReceiverFlag",
            "NewApi", "MissingPermission", "ForegroundServiceType", "WrongConstant",
        )
        // QUERY_ALL_PACKAGES is needed to list every app that can use the mic (sideloaded app, not on Play).
        disable += setOf("QueryAllPackagesPermission", "GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

// AndroidX's profile installer adds an exported receiver; it only speeds up the first start.
configurations.configureEach {
    exclude(group = "androidx.profileinstaller", module = "profileinstaller")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    // Optional: only the "one-tap lock" extra uses Shizuku. Everything else works without it.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
