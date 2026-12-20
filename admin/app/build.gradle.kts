plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release: own key, never the reader's / Sorati's / Kadr's. It lives OUTSIDE the repo (work/keys/sutoor-admin.jks, password in
// work/keys/admin-pass or env SUTOOR_ADMIN_KS_PASS). Debug: the repo's committed debug-only key (signing/debug.jks) so CI can build.
val adminKs = rootProject.file(System.getenv("SUTOOR_ADMIN_KS") ?: "../../keys/sutoor-admin.jks")
val adminPassFile = rootProject.file(System.getenv("SUTOOR_ADMIN_KS_PASSFILE") ?: "../../keys/admin-pass")
val adminPass = System.getenv("SUTOOR_ADMIN_KS_PASS") ?: (if (adminPassFile.exists()) adminPassFile.readText().trim() else "")
val screenshots = providers.gradleProperty("screenshots").isPresent

android {
    namespace = "app.sutoor.admin"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        applicationId = "app.sutoor.admin"
        minSdk = 26
        targetSdk = 36
        versionCode = 111 // 1.0.0-rcN => 100 + N; X.Y.Z => X*100 + Y*10 + Z (synced with Sutoor reader)
        versionName = "1.1.1"
        vectorDrawables.useSupportLibrary = true
    }
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("../signing/debug.jks")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("admin") {
            storeFile = adminKs
            storePassword = adminPass
            keyAlias = "sutoor-admin"
            keyPassword = adminPass
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug"); applicationIdSuffix = ".dev"; versionNameSuffix = "-dev" }
        release {
            // R8 + resource shrinking; Tink/protobuf-lite keep rules in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (adminKs.exists()) signingConfig = signingConfigs.getByName("admin")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/AL2.0", "META-INF/LGPL2.1") }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = screenshots
        unitTests.all { t ->
            if (screenshots) {
                t.systemProperty("roborazzi.test.record", "true")
                t.systemProperty("robolectric.graphicsMode", "NATIVE")
                t.maxHeapSize = "3g"
            } else t.exclude("**/screenshots/**")
        }
    }
    // Roborazzi screenshots (x86_64 CI only, -Pscreenshots), same pattern as the reader.
    if (screenshots) sourceSets.getByName("test").apply { java.srcDir("src/screenshotTest/java"); kotlin.srcDir("src/screenshotTest/java") }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.fragment:fragment-ktx:1.9.0")
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Liquid-glass look shared with the reader (Apache-2.0)
    implementation("dev.chrisbanes.haze:haze:2.0.1")
    implementation("dev.chrisbanes.haze:haze-blur:2.0.1")
    implementation("dev.chrisbanes.haze:haze-glass:2.0.1")
    // Ed25519 device key (pure Java, works on every API level; Apache-2.0)
    implementation("com.google.crypto.tink:tink-android:1.23.0")
    // #186 owner-phone alerts: periodic signed poll, no FCM (Apache-2.0)
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    if (screenshots) {
        testImplementation("org.robolectric:robolectric:4.17")
        testImplementation("io.github.takahirom.roborazzi:roborazzi:1.76.0")
        testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.76.0")
        testImplementation("androidx.compose.ui:ui-test-junit4")
        debugImplementation("androidx.compose.ui:ui-test-manifest")
    }
}
