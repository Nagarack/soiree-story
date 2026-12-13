plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Clés intégrées à l'appli : lues depuis les "secrets" GitHub au moment de la compilation,
// jamais écrites dans le code (le dépôt est public).
fun secret(name: String): String =
    "\"" + (System.getenv(name) ?: "").trim().replace("\\", "").replace("\"", "") + "\""

android {
    namespace = "fr.soiree.story"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.soiree.story"
        minSdk = 26
        targetSdk = 35
        versionCode = 20
        versionName = "3.8"
        buildConfigField("String", "DEF_CF_ACCOUNT", secret("CF_ACCOUNT_ID"))
        buildConfigField("String", "DEF_CF_TOKEN", secret("CF_TOKEN"))
        buildConfigField("String", "DEF_POL_KEY", secret("POLLINATIONS_KEY"))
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
    buildFeatures {
        buildConfig = true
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
