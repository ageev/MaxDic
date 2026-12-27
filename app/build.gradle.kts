plugins {
    id("com.android.application")
}

// Set by CI on pushes. Without it the build uses the normal debug key, so forks and pull requests still build.
val keystorePath: String? = System.getenv("MAXDIC_KEYSTORE")?.takeIf { it.isNotBlank() }

android {
    namespace = "a.maxdic"
    compileSdk = 37

    defaultConfig {
        // Android sorts third-party selection-menu items by package name, so "a." comes before "com.".
        applicationId = "a.maxdic"
        minSdk = 36
        targetSdk = 37
        versionCode = 6
        versionName = "0.6-probe"
    }

    signingConfigs {
        if (keystorePath != null) {
            getByName("debug") {
                storeFile = file(keystorePath)
                storeType = "pkcs12"
                storePassword = System.getenv("MAXDIC_KEYSTORE_PASSWORD")
                keyAlias = "maxdic"
                keyPassword = System.getenv("MAXDIC_KEYSTORE_PASSWORD")
            }
        }
    }
}
