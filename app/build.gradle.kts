import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val demoKeys = Properties().apply {
    rootProject.file("demo-api-keys.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
fun demoKey(name: String): String = System.getenv(name)?.takeIf { it.isNotBlank() }
    ?: demoKeys.getProperty(name, "")
fun quotedBuildValue(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "org.accesspath.prototype"
    compileSdk = 35
    defaultConfig {
        applicationId = "org.accesspath.prototype"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "2.0.0-rc1"
    }
    buildTypes {
        getByName("debug") {
            buildConfigField("String", "DEMO_GEMINI_API_KEY", quotedBuildValue(demoKey("ACCESSPATH_GEMINI_API_KEY")))
            buildConfigField("String", "DEMO_ORS_API_KEY", quotedBuildValue(demoKey("ACCESSPATH_ORS_API_KEY")))
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "DEMO_GEMINI_API_KEY", "\"\"")
            buildConfigField("String", "DEMO_ORS_API_KEY", "\"\"")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui:1.7.8")
    implementation("androidx.compose.foundation:foundation:1.7.8")
    implementation("androidx.compose.material:material:1.7.8")
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.mediapipe:tasks-vision:0.10.35")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("org.maplibre.gl:android-sdk:11.13.1")
    testImplementation("junit:junit:4.13.2")
}
