// Tests only. A tiny app that records from the mic for a few seconds, so the
// emulator tests can check that Complete Privacy catches another app using it.
plugins { id("com.android.application") }

android {
    namespace = "test.fakerecorder"
    compileSdk = 35
    defaultConfig {
        applicationId = "test.fakerecorder"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
