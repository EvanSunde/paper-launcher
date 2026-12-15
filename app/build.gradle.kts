plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val glassTest = providers.gradleProperty("paperGlassTest").map { it == "true" }.getOrElse(false)

android {
    namespace = "app.atmos"
    compileSdk = 36

    defaultConfig {
        applicationId = if (glassTest) "app.atmos.launcher.glasstest" else "app.atmos.launcher.preview"
        manifestPlaceholders["paperAppLabel"] = if (glassTest) "Paper Glass Test" else "@string/app_name"
        manifestPlaceholders["paperSettingsLabel"] = if (glassTest) "Paper Glass Test Settings" else "@string/settings_title"
        minSdk = 31
        targetSdk = 35
        versionCode = 14
        versionName = "0.12.2-preview"
        // Use the ARM package for the Realme preview without packaging emulator ABIs.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sign this optimized preview artifact separately, using its dedicated key.
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging { resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES", "/META-INF/INDEX.LIST", "/META-INF/*.kotlin_module.bak", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF", "/META-INF/native-image/**") }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
            it.maxHeapSize = "3g"
            it.systemProperty("roborazzi.test.record", "true")
        }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("com.google.ai.edge.litert:litert:1.4.1") // Spatial, CPU only; weights are downloaded explicitly.
    implementation("androidx.health.connect:connect-client:1.1.0")
    // On-device ML served by Google Play services: nothing large is added to the APK.
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    implementation("com.google.android.gms:play-services-mlkit-image-labeling:16.0.8")
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    implementation("com.anthropic:anthropic-java:3.16.0")

    // JVM screenshot tests: the real Compose UI rendered with Robolectric's native graphics.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.52.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.52.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
