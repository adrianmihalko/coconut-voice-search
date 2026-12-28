import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Same signing setup as :app (see app/build.gradle.kts).
val signingProps = (System.getenv("LOCAL_VOICE_SIGNING")
    ?: "${System.getProperty("user.home")}/dev/local-voice-signing/signing.properties")
    .let(::File)
    .takeIf { it.isFile }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

// "Coconut Voice Search Setup": carries the Coconut Voice Search APK and installs it through a PackageInstaller
// session. Android 13+ marks apps opened from a downloaded file (e.g. via Downloader) as
// "restricted" and Android TV has no switch to lift that, which leaves the accessibility
// service impossible to turn on. Session installs are not restricted.
android {
    namespace = "dev.homenetwork.localvoice.installer"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.homenetwork.localvoice.installer"
        minSdk = 24
        targetSdk = 34
        // Keep in step with app/build.gradle.kts.
        versionCode = 5
        versionName = "0.1.4"
    }

    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("bundled"))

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

val copyLocalVoice = tasks.register<Copy>("copyLocalVoice") {
    dependsOn(":app:assembleRelease")
    from(project(":app").layout.buildDirectory.file("outputs/apk/release/app-release.apk"))
    into(layout.buildDirectory.dir("bundled"))
    rename { "local-voice.apk" }
}
tasks.named("preBuild") { dependsOn(copyLocalVoice) }
