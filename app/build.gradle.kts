plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val readium = "3.4.0"
// Release key lives OUTSIDE the repo (work/keys/sutoor.jks; password in env SUTOOR_KS_PASS). Path overridable with env SUTOOR_KS.
// When the file is missing (CI, other checkouts) the release variant is simply left unsigned.
val releaseKs = rootProject.file(System.getenv("SUTOOR_KS") ?: "../../keys/sutoor.jks")
val screenshots = providers.gradleProperty("screenshots").isPresent

android {
    namespace = "app.sutoor.reader"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        applicationId = "app.sutoor.reader"
        minSdk = 26
        targetSdk = 36
        versionCode = 403 // 4.0.3 — All new features as native in-book GlassSwitchRow toggles matching original card
        versionName = "4.0.3"
        vectorDrawables.useSupportLibrary = true
    }
    signingConfigs {
        // Shared debug key (committed, debug-only) so local and CI debug APKs install over each other.
        getByName("debug") {
            storeFile = rootProject.file("signing/debug.jks")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("sutoor") {
            storeFile = releaseKs
            storePassword = System.getenv("SUTOOR_KS_PASS") ?: ""
            keyAlias = "sutoor"
            keyPassword = System.getenv("SUTOOR_KS_PASS") ?: ""
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".dev"; versionNameSuffix = "-dev"; isPseudoLocalesEnabled = true /* [track-c] en-XA, ar-XB */ }
        release {
            // R8 full mode + resource shrinking; JNI/reflection users are kept in proguard-rules.pro (see docs/RELEASE.md).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKs.exists()) signingConfig = signingConfigs.getByName("sutoor")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true }
    bundle {
        // Lossless splits only: ABI + density. Language splits stay OFF because the in-app language picker (17 languages,
        // per-app locales) must find every translation on the device without Play Core on-demand downloads.
        abi { enableSplit = true }
        density { enableSplit = true }
        language { enableSplit = false }
    }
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
    // Roborazzi screenshot tests live in src/screenshotTest and only compile with -Pscreenshots (x86_64 CI):
    // Robolectric's native graphics have no linux-arm64 build, so the local arm64 build skips them.
    if (screenshots) sourceSets.getByName("test").apply { java.srcDir("src/screenshotTest/java"); kotlin.srcDir("src/screenshotTest/java") }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.fragment:fragment-ktx:1.9.0")
    implementation("androidx.core:core-ktx:1.19.0")
    // v1.1 startup (Omar recording 2026-12-14): SplashScreen API on every Android version + ART profile install
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.readium.kotlin-toolkit:readium-shared:$readium")
    implementation("org.readium.kotlin-toolkit:readium-streamer:$readium")
    implementation("org.readium.kotlin-toolkit:readium-navigator:$readium")
    implementation("org.readium.kotlin-toolkit:readium-adapter-pdfium:$readium")
    implementation("org.jsoup:jsoup:1.23.2")
    // Glass: real backdrop blur + Liquid-Glass refraction (Apache-2.0, github.com/chrisbanes/haze)
    implementation("dev.chrisbanes.haze:haze-blur:2.0.1")
    implementation("dev.chrisbanes.haze:haze-glass:2.0.1")
    // [track-a] formats/sync/privacy (see docs/tracks/a.md for licences)
    implementation("org.apache.commons:commons-compress:1.27.1") // Apache-2.0: 7z (CB7, archive browsing)
    implementation("org.tukaani:xz:1.10")                        // public domain (0BSD): LZMA/LZMA2 for 7z
    implementation("androidx.work:work-runtime-ktx:2.10.1")      // Apache-2.0: scheduled auto backup (#116)
    implementation("androidx.biometric:biometric:1.1.0")          // Apache-2.0: app lock / private shelf (#128)
    implementation("com.google.zxing:core:3.5.3")                 // Apache-2.0: reading-list QR codes (#13)
    // [track-b] Sutoor PDF engine: PDFium Java binding (same one Readium's adapter bundles, Apache-2.0) + PDFBox text/ink (Apache-2.0)
    implementation("com.github.marain87:PdfiumAndroid:1.9.8")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // [track-b] on-device OCR (Tesseract4Android, Apache-2.0; tessdata_fast ara+eng models in assets/tessdata, Apache-2.0)
    implementation("com.github.adaptech-cz.Tesseract4Android:tesseract4android:4.8.0")
    // [track-d] Audiobook player MP3/M4B (#98) + background session (Apache-2.0, developer.android.com/media/media3)
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    testImplementation("junit:junit:4.13.2")
    if (screenshots) {
        testImplementation("org.robolectric:robolectric:4.17")
        testImplementation("io.github.takahirom.roborazzi:roborazzi:1.76.0")
        testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.76.0")
        testImplementation("androidx.compose.ui:ui-test-junit4")
        debugImplementation("androidx.compose.ui:ui-test-manifest")
    }
}
