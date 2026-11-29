# Keep Room Entities and DAOs
-keep class com.example.data.local.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Keep Firebase Models & Annotations
-keepattributes *Annotation*,Signature,EnclosingMethod
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# Keep Compose & Coroutines
-keepattributes InnerClasses,Signature,EnclosingMethod
-keepclassmembers class * {
    @androidx.compose.runtime.Composable <methods>;
}

# Keep SQLCipher
-keep class net.sqlcipher.** { *; }
-dontwarn net.sqlcipher.**

# Keep Biometric & Security Crypto
-keep class androidx.biometric.** { *; }
-keep class androidx.security.crypto.** { *; }
