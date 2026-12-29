plugins {
    id("com.android.application")
}

android {
    namespace = "a.maxdic"
    compileSdk = 37

    defaultConfig {
        // Android sorts third-party selection-menu items by package name, so "a." comes before "com.".
        applicationId = "a.maxdic"
        minSdk = 36
        targetSdk = 37
        versionCode = 15
        versionName = "0.14"
    }

    // Google Play metadata, encrypted for Google. Nobody else can read it, so F-Droid does not accept it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}
