# Sutoor reader — R8 rules for the minified release (1.0.0-rc3).
# Principle: R8 shrinks Compose/AndroidX/Kotlin/icons freely; libraries that call back from native code (JNI) or look classes
# up by name are kept whole, because a stripped field or method there only fails at run time on a device.

-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# --- Readium 3.4 (EPUB/PDF engine). Ships no consumer rules; uses WebView JS bridges, Parcelables and reflection-built
# navigator fragments (FragmentFactory). Keep it whole.
-keep class org.readium.** { *; }
-keep interface org.readium.** { *; }
-dontwarn org.readium.**

# --- PDFium (JNI: native code reads/writes fields of PdfDocument, builds Bookmark/Link/Size objects by name).
-keep class com.shockwave.pdfium.** { *; }
-dontwarn com.shockwave.pdfium.**
# AndroidPdfViewer used by Readium's PDFium adapter.
-keep class com.github.barteksc.pdfviewer.** { *; }
-dontwarn com.github.barteksc.pdfviewer.**

# --- Tesseract4Android / Leptonica (JNI callbacks: TessBaseAPI.onProgressValues, native pointer fields).
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }

# --- PdfBox-Android: its consumer rules allow obfuscation of reflectively created handlers; keep it whole instead
# (font/glyph resources are loaded by class-relative names, filters by name).
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn com.tom_roush.pdfbox.**

# --- commons-compress (7z/CB7) + xz: optional codecs that are not on the classpath.
-dontwarn org.apache.commons.compress.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
-keep class org.tukaani.xz.** { *; }

# --- jsoup optional deps.
-dontwarn org.jspecify.**
-dontwarn com.google.re2j.**

# --- App: offline-mode guard and anything addressed by name. NetGuard is now called directly (see RemoteNet), the keep is
# a belt-and-braces guarantee for older call sites and the network log.
-keep class app.sutoor.reader.privacy.NetGuard { *; }
# JavaScript bridges injected into Readium's WebView.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
# Enums persisted by name in prefs/backups (valueOf on stored strings).
-keepclassmembers enum app.sutoor.reader.** { public static **[] values(); public static ** valueOf(java.lang.String); }

# --- v1.1.1 startup & rendering safety (SplashScreen, Haze glass/blur, WorkManager workers, CrashGuard)
-keep class androidx.core.splashscreen.** { *; }
-keep class dev.chrisbanes.haze.** { *; }
-dontwarn dev.chrisbanes.haze.**
-keep class app.sutoor.reader.sync.AutoBackup$Worker { *; }
-keep class app.sutoor.reader.CrashGuard { *; }
