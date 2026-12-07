import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The release key is read from keystore.properties beside settings.gradle.kts, which is never committed:
// the release workflow writes it from the repository's secrets, and on the author's PC it points to the key
// outside the repository. Without the file a release build stays unsigned.
val keystore = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }
}

android {
    namespace = "io.github.esteemworks.andito"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.esteemworks.andito"
        minSdk = 28
        targetSdk = 34
        versionCode = 51
        versionName = "0.23.0"
    }

    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        // A debug build installs beside the release one, so pictures can be looked at on a TV whose
        // Andito is signed with the release key: same code, its own app id and its own files.
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        release {
            isMinifyEnabled = false
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
        // For measuring how long the pictures take: not debuggable, so the code runs as in a release
        // build, but it installs beside the release like a debug build. See the README.
        create("bench") {
            initWith(getByName("release"))
            isDebuggable = false
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-bench"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

// No libraries on purpose: the TV has 1.8 GB of memory, the app uses the platform's own views only.
dependencies {
}
