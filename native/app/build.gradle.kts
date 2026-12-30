import java.time.LocalDate

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
}

// The same key as every earlier version, so this installs over them and keeps the TV connected. Not in the repository.
val signingFolder = rootProject.file("../android/signing")

android {
    namespace = "in.home.tvremote"
    buildToolsVersion = "37.0.0"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "in.home.tvremote"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.currentTimeMillis() / 60000).toInt()
        versionName = LocalDate.now().toString().replace('-', '.')
    }
    androidResources { localeFilters += listOf("en", "mr") }
    signingConfigs {
        if (signingFolder.exists()) create("home") {
            storeFile = signingFolder.resolve("key.jks")
            storePassword = signingFolder.resolve("password").readText().trim()
            keyAlias = "tv"
            keyPassword = storePassword
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("home")
        }
        debug { applicationIdSuffix = ".test" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions { unitTests { isIncludeAndroidResources = true } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    testImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.84.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.84.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
