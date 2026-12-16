# Keep Room Entities and DAOs
-keep class com.example.data.local.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Keep Firebase Models & Annotations
-keepattributes *Annotation*,Signature,EnclosingMethod
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# Keep Firebase App Check & Play Integrity
-keep class com.google.firebase.appcheck.** { *; }
-keep class com.google.android.play.core.integrity.** { *; }
-dontwarn com.google.android.play.core.integrity.**

# Keep Compose & Coroutines
-keepattributes InnerClasses,Signature,EnclosingMethod
-keepclassmembers class * {
    @androidx.compose.runtime.Composable <methods>;
}

# Keep SQLCipher (legacy + sqlcipher-android zetetic)
-keep class net.sqlcipher.** { *; }
-dontwarn net.sqlcipher.**
-keep class net.zetetic.** { *; }
-dontwarn net.zetetic.**
-keep class androidx.sqlite.** { *; }

# Keep Auth, Scan, Biometric & Security Crypto
-keep class com.example.auth.** { *; }
-keep class com.example.scan.** { *; }
-keep class androidx.biometric.** { *; }
-keep class androidx.security.crypto.** { *; }

# Keep WorkManager & Cloud Sync Workers
-keep class * extends androidx.work.CoroutineWorker { *; }
-keep class androidx.work.** { *; }
-keep class com.example.data.sync.** { *; }
-keep class com.example.location.** { *; }
