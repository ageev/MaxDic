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
        versionCode = 1
        versionName = "0.1-probe"
    }
}
