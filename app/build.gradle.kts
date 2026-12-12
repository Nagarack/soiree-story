plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fr.soiree.story"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.soiree.story"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "2.9"
    }

    // Clé de signature fixe : chaque nouvelle version s'installe par-dessus l'ancienne
    // (sans elle, GitHub signerait chaque build avec une clé différente).
    signingConfigs {
        create("fixe") {
            storeFile = file("soiree.keystore")
            storePassword = "soireestory"
            keyAlias = "soiree"
            keyPassword = "soireestory"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("fixe")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixe")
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

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
