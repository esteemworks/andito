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
        versionCode = 48
        versionName = "0.20.3"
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
        release {
            isMinifyEnabled = false
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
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
