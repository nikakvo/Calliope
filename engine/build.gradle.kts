plugins {
    alias(libs.plugins.android.library)
}
android {
    namespace = "com.nikakvo.calliope.engine"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    ndkVersion = "30.0.16248370"
    defaultConfig {
        minSdk = 29
        // Release: arm64-v8a only; -Pcalliope.abis=x86_64 for emulator test builds
        ndk { abiFilters += (providers.gradleProperty("calliope.abis").orNull ?: "arm64-v8a").split(",") }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
dependencies {
    // Text rules of the Glas BG voices
    api(project(":text"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    // Sonic time stretching (fast speech beyond Piper's length_scale range)
    api(libs.media3.common)
    testImplementation(libs.junit)
}
