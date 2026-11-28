import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("io.github.takahirom.roborazzi")
}

android {
    namespace = "io.github.realkhfan.vigore"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.realkhfan.vigore"
        minSdk = 26
        targetSdk = 36
        versionCode = 16
        versionName = "1.4.2"
        // The barcode reader is native code; phones are ARM. Leaving out x86 keeps the APK about 3 MB smaller.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        create("release") {
            System.getenv("VIGORE_KEYSTORE")?.let { storeFile = file(it) }
            storePassword = System.getenv("VIGORE_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("VIGORE_KEY_ALIAS")
            keyPassword = System.getenv("VIGORE_KEY_PASSWORD") ?: System.getenv("VIGORE_KEYSTORE_PASSWORD")
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Without the key in the environment the release is debug-signed and can't update a real install.
            signingConfig = if (System.getenv("VIGORE_KEYSTORE") != null) signingConfigs["release"] else signingConfigs["debug"]
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // No Google-encrypted dependency report inside the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Room's exported schemas, so tests can build a 0.1 database and upgrade it. Robolectric reads the app's own
    // assets, so they go into debug builds (a few KB); release builds don't carry them.
    sourceSets["debug"].assets.srcDir("$projectDir/schemas")

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED", "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED")
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
            }
        }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// Room writes each database version's schema here, so later versions can be migrated and tested against it.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    // 3.0.2 matches this project's Kotlin (3.1 needs the 2.3 standard library).
    implementation("io.github.zxing-cpp:android:3.0.2")
    // Tesseract OCR for label reading (Maven Central, Apache-2.0; arm64-v8a only, brings the English model).
    implementation("dev.ffmpegkit-maintained:tesseract-android:5.5.0")
    ksp("androidx.room:room-compiler:2.8.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.77.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.77.0")
    testImplementation(platform("androidx.compose:compose-bom:2026.06.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.room:room-testing:2.8.5")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
