import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Same signing setup as :app (see app/build.gradle.kts).
val signingProps = (System.getenv("COCONUT_SIGNING")
    ?: "${System.getProperty("user.home")}/.config/coconut-voice-search-signing/signing.properties")
    .let(::File)
    .takeIf { it.isFile }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

// "Coconut Installer": carries the app and installs it; shared/ApkInstaller.kt says why.
android {
    namespace = "io.github.adrianmihalko.coconutvoicesearch.installer"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.adrianmihalko.coconutvoicesearch.installer"
        minSdk = 24
        targetSdk = 34
        // Keep in step with app/build.gradle.kts.
        versionCode = 8
        versionName = "0.2.2"
    }

    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("bundled"))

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

    // The bundled APK is already a zip; storing it as-is keeps the copy fast.
    androidResources { noCompress += "apk" }
}

val bundleApp = tasks.register<Sync>("bundleApp") {
    dependsOn(":app:assembleRelease")
    from(project(":app").layout.buildDirectory.file("outputs/apk/release/app-release.apk"))
    into(layout.buildDirectory.dir("bundled"))
    rename { "app.apk" }
}
tasks.named("preBuild") { dependsOn(bundleApp) }
