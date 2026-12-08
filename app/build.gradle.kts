import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}
// Release signing is read from keystore.properties in the project root (git-ignored, never committed).
// Keys: storeFile, storePassword, keyAlias, keyPassword
// Or from Gradle properties (sign_path, store_password, key_alias, key_password), e.g. the
// ORG_GRADLE_PROJECT_* environment variables set by build.sh, so passwords never touch a file.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
    mapOf(
        "storeFile" to "sign_path",
        "storePassword" to "store_password",
        "keyAlias" to "key_alias",
        "keyPassword" to "key_password",
    ).forEach { (key, gradleProp) ->
        if (getProperty(key) == null) {
            providers.gradleProperty(gradleProp).orNull?.let { setProperty(key, it) }
        }
    }
}

android {
    namespace = "com.nikakvo.calliope"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    ndkVersion = "30.0.16248370"
    defaultConfig {
        applicationId = "com.nikakvo.calliope"
        minSdk = 29
        targetSdk = 37
        versionCode = 5
        versionName = "0.3.1"
        // Release: arm64-v8a only; -Pcalliope.abis=x86_64 for emulator test builds
        ndk { abiFilters += (providers.gradleProperty("calliope.abis").orNull ?: "arm64-v8a").split(",") }
    }
    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without a configured keystore the release APK stays unsigned (build.sh refuses that)
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    packaging {
        jniLibs { useLegacyPackaging = false }
    }
}
dependencies {
    implementation(project(":ttsservice"))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
}
