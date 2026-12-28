import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing key lives outside the repo. Point COCONUT_SIGNING at a properties file
// with storeFile/storePassword/keyAlias/keyPassword; without it, release builds use the debug key.
val signingProps = (System.getenv("COCONUT_SIGNING")
    ?: "${System.getProperty("user.home")}/.config/coconut-voice-search-signing/signing.properties")
    .let(::File)
    .takeIf { it.isFile }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

android {
    namespace = "io.github.adrianmihalko.coconutvoicesearch"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.adrianmihalko.coconutvoicesearch"
        minSdk = 24
        targetSdk = 34
        versionCode = 8
        versionName = "0.2.2"
    }

    sourceSets["main"].java.srcDir(rootProject.file("shared"))

    signingConfigs {
        if (signingProps != null) {
            create("release") {
                storeFile = File(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
