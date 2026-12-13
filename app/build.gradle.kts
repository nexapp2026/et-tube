plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.nexapp.ettube"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nexapp.ettube"
        // Android Auto only shows parked apps from phones on Android 15+, so nothing older matters.
        minSdk = 26
        targetSdk = 35
        // Supplied by CI so every build is newer than the last (Android updates in place only then).
        versionCode = (System.getenv("ETTUBE_BUILD") ?: "1").toInt()
        versionName = System.getenv("ETTUBE_VERSION") ?: "0.1.0"
    }

    // The same key for every build, or Android refuses to update the installed app.
    val keystoreFile = System.getenv("ETTUBE_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { file(it) }
    val keystorePassword = System.getenv("ETTUBE_KEYSTORE_PASSWORD")
    val canSign = keystoreFile != null && keystoreFile.exists() && !keystorePassword.isNullOrBlank()

    signingConfigs {
        if (canSign) {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = "ettube"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (canSign) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // A private app, never sent to a store: lint findings must not stop a build.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    // Only for one switch: stop the WebView from adding the app's name to every request.
    implementation("androidx.webkit:webkit:1.12.1")
}
