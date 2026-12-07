plugins {
    alias(libs.plugins.android.library)
}
android {
    namespace = "com.nikakvo.calliope.ttsservice"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 29
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
dependencies {
    api(project(":engine"))
    api(project(":text"))
    implementation(libs.androidx.core)
    implementation(libs.kotlinx.coroutines.android)
}
