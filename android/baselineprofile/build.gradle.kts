// v2.2.0 (A9): generates the app-owned baseline profile on an emulator or a device.
//
// This is a self-instrumenting `com.android.test` module: the test APK is its own instrumentation target and drives the
// real app through `BaselineProfileRule`. It is not part of the shipped APKs. The profile it generates is copied to
// `app/src/<variant>/generated/baselineProfiles/baseline-prof.txt` by `:app:generate...BaselineProfile`; the
// `.github/workflows/emulator.yml` job "baseline-profile" runs that only on workflow_dispatch, not on every pull request.
plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}

android {
    namespace = "nl.tufein.openconnect.baselineprofile"

    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The app has two channels (github and store); the test module must declare the same dimension, or Gradle cannot
    // choose which app variant to profile ("cannot choose between github... and store...").
    flavorDimensions += "channel"
    productFlavors {
        create("github") { dimension = "channel" }
        create("store") { dimension = "channel" }
    }

    // The app this profile is generated for. `self-instrumenting` makes the test module its own target instead of a
    // separate test APK that has to be installed next to another one.
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test.espresso:espresso-core:3.6.1")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
}
