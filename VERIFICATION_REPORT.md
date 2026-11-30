# VERIFICATION_REPORT.md

## 1. نتيجة `compile_applet`
```text
Build succeeded - the applet is compiled
```

---

## 2. نتائج البحث في كل ملفات المشروع (`.kt`, `.kts`, `.xml`, `.toml`, `.yml`, `.properties`)

- `ExposedDropdownMenuBox`: `0`
- `menuAnchor`: `0`
- `signingConfigs`: `0`
- `debug.keystore`: `6`
  أول 3 نتائج:
  ```text
  ./.github/workflows/main.yml:51:        if [ -f debug.keystore.base64 ]; then
  ./.github/workflows/main.yml:52:          echo "Restoring fixed debug keystore from debug.keystore.base64..."
  ./.github/workflows/main.yml:53:          base64 -d debug.keystore.base64 > ~/.android/debug.keystore
  ```
  السبب: هذه النتائج الست كلها داخل خطوة `Restore fixed debug keystore and print SHA-1 / SHA-256` في `.github/workflows/main.yml` لتجهيز `~/.android/debug.keystore` الافتراضي في CI، ولا توجد أي إشارة إلى `debug.keystore` أو `signingConfigs` في `app/build.gradle.kts` أو أي ملف `.kt`/`.kts`.
- `MAPS_API_KEY`: `0`
- `play-services-maps`: `0`
- `play-services-location`: `0`
- `SyncLogEntry`: `0`
- `SyncLogScreen`: `0`

---

## 3. النص الحرفي الكامل لقسم `steps` في `.github/workflows/main.yml`

```yaml
    steps:
    - name: Checkout repository
      uses: actions/checkout@v4

    - name: Verify Android project structure & Firebase config
      env:
        GOOGLE_SERVICES_JSON: ${{ secrets.GOOGLE_SERVICES_JSON }}
      run: |
        echo "Checking required Android files..."
        test -f settings.gradle.kts
        test -f build.gradle.kts
        test -f app/build.gradle.kts
        test -f gradle/libs.versions.toml
        if [ ! -f app/google-services.json ] && [ -n "$GOOGLE_SERVICES_JSON" ]; then
          printf '%s' "$GOOGLE_SERVICES_JSON" > app/google-services.json
          echo "Restored app/google-services.json from GOOGLE_SERVICES_JSON secret."
        fi
        if [ -f app/google-services.json ]; then
          echo "Found app/google-services.json"
        else
          echo "::warning::app/google-services.json is missing; APK will build, but Google Sign-In requires uploading app/google-services.json or setting the GOOGLE_SERVICES_JSON secret."
        fi

    - name: Set up JDK 21
      uses: actions/setup-java@v4
      with:
        java-version: '21'
        distribution: 'temurin'

    - name: Setup Android SDK
      uses: android-actions/setup-android@v3
      with:
        packages: 'platform-tools build-tools;36.0.0 platforms;android-36'

    - name: Restore fixed debug keystore and print SHA-1 / SHA-256
      run: |
        mkdir -p ~/.android
        if [ -f debug.keystore.base64 ]; then
          echo "Restoring fixed debug keystore from debug.keystore.base64..."
          base64 -d debug.keystore.base64 > ~/.android/debug.keystore
        else
          echo "debug.keystore.base64 not found; generating a new debug keystore..."
          keytool -genkey -v \
            -keystore ~/.android/debug.keystore \
            -storepass android \
            -alias androiddebugkey \
            -keypass android \
            -keyalg RSA \
            -keysize 2048 \
            -validity 10000 \
            -dname "CN=Android Debug,O=Android,C=US"
        fi

        echo "=== DEBUG KEYSTORE FINGERPRINTS ==="
        keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android | tee /tmp/keystore_info.txt
        SHA1=$(grep -m1 "SHA1:" /tmp/keystore_info.txt | sed 's/.*SHA1:[[:space:]]*//')
        SHA256=$(grep -m1 "SHA256:" /tmp/keystore_info.txt | sed 's/.*SHA256:[[:space:]]*//')
        echo "STATIC_DEBUG_SHA1=$SHA1"
        echo "STATIC_DEBUG_SHA256=$SHA256"

        {
          echo "### KASA NOVA Debug Keystore Fingerprints"
          echo "- **SHA-1**: \`$SHA1\`"
          echo "- **SHA-256**: \`$SHA256\`"
        } >> "$GITHUB_STEP_SUMMARY"

    - name: Setup Gradle
      uses: gradle/actions/setup-gradle@v4
      with:
        gradle-version: '9.3.1'


    - name: Build Debug APK
      run: gradle clean assembleDebug --no-daemon

    - name: Upload APK
      uses: actions/upload-artifact@v4
      with:
        name: KASA-NOVA-Debug-APK
        path: app/build/outputs/apk/debug/app-debug.apk
        if-no-files-found: error
        retention-days: 14

    - name: Run Unit & Robolectric Tests
      if: always()
      continue-on-error: true
      run: gradle :app:testDebugUnitTest --no-daemon

    - name: Upload Test Report
      if: always()
      uses: actions/upload-artifact@v4
      with:
        name: test-results
        path: app/build/reports/tests/testDebugUnitTest/
        if-no-files-found: ignore
        retention-days: 14
```

---

## 4. النصوص الحرفية الكاملة للملفات المطلوبة

### `app/build.gradle.kts`
```kotlin
import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  id("com.google.gms.google-services")
  alias(libs.plugins.firebase.crashlytics)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.kasanova.hmkgwz"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  buildTypes {
    release {
      isDebuggable = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
    debug {
      isMinifyEnabled = false
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.exifinterface)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  implementation(libs.firebase.ai)
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.auth)
  implementation(libs.firebase.crashlytics)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.debug)
  implementation(libs.firebase.functions)
  implementation(libs.androidx.biometric)
  implementation(libs.sqlcipher.android)
  implementation(libs.androidx.sqlite.ktx)
  implementation(libs.androidx.security.crypto)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)

  testImplementation(platform(libs.androidx.compose.bom))
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
```

### `gradle.properties`
```properties
# Project-wide Gradle settings.
# IDE (e.g. Android Studio) users:
# Gradle settings configured through the IDE *will override*
# any settings specified in this file.
# For more details on how to configure your build environment visit
# http://www.gradle.org/docs/current/userguide/build_environment.html
# Specifies the JVM arguments used for the daemon process.
# The setting is particularly useful for tweaking memory settings.
org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8
# When configured, Gradle will run in incubating parallel mode.
# This option should only be used with decoupled projects. For more details, visit
# https://developer.android.com/r/tools/gradle-multi-project-decoupled-projects
org.gradle.parallel=true
# Kotlin code style for this project: "official" or "obsolete":
kotlin.code.style=official
# Enables namespacing of each library's R class so that its R class includes only the
# resources declared in the library itself and none from the library's dependencies,
# thereby reducing the size of the R class for that library
android.nonTransitiveRClass=true
org.gradle.caching=false
org.gradle.configuration-cache=true
# Set the maximum number of workers to 4 to avoid overloading the machine.
org.gradle.workers.max=4
# Set the Kotlin compiler execution strategy to in-process to avoid "Could not
# connect to Kotlin compile daemon" error.
kotlin.compiler.execution.strategy=in-process
# Allow the google-services plugin to work even if the google-services.json is not present.
googleServices.missing.passthrough=true
```

### `app/src/main/java/com/example/core/DbSafety.kt`
```kotlin
package com.example.core

import android.content.Context
import java.io.File
import java.security.SecureRandom

object DbSafety {
    private const val PREF_KEY_PASSPHRASE = "kasa_sqlcipher_passphrase_hex"

    fun getPassphraseHex(context: Context): String {
        val prefs = try {
            KasaPreferences.get(context)
        } catch (e: Exception) {
            KasaPreferences.reset(context)
            KasaPreferences.get(context)
        }
        var hex = prefs.getString(PREF_KEY_PASSPHRASE, null)
        if (hex == null || hex.length != 64) {
            val randomBytes = ByteArray(32)
            SecureRandom().nextBytes(randomBytes)
            hex = randomBytes.joinToString("") { "%02x".format(it) }
            prefs.edit().putString(PREF_KEY_PASSPHRASE, hex).commit()
        }
        return hex
    }

    fun getPassphraseBytes(context: Context): ByteArray {
        val hex = getPassphraseHex(context)
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    fun getOrCreateDeviceEncryptionKey(context: Context): Pair<ByteArray, String> {
        val hex = getPassphraseHex(context)
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return bytes to hex
    }

    fun passphrase(context: Context): ByteArray = getPassphraseBytes(context)

    fun quarantine(context: Context, dbName: String) {
        val dbFile = context.getDatabasePath(dbName)
        val timestamp = System.currentTimeMillis()
        val filesToQuarantine = listOf(
            dbFile,
            File(dbFile.parentFile, "${dbFile.name}-wal"),
            File(dbFile.parentFile, "${dbFile.name}-shm"),
            File(dbFile.parentFile, "${dbFile.name}-journal")
        )
        for (f in filesToQuarantine) {
            if (f.exists()) {
                runCatching {
                    val quarantined = File(f.parentFile, "${f.name}.unreadable-$timestamp")
                    f.renameTo(quarantined)
                }
            }
        }
    }
}
```

### `app/src/main/java/com/example/core/KasaPreferences.kt`
```kotlin
package com.example.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.KeyStore

/**
 * Provides EncryptedSharedPreferences backed by Android Keystore MasterKey with automatic fallback recovery on corruption.
 */
object KasaPreferences {
    private const val PREFS_FILE_NAME = "kasa_nova_encrypted_prefs"
    
    @Volatile
    private var instance: SharedPreferences? = null

    fun get(context: Context): SharedPreferences {
        return instance ?: synchronized(this) {
            instance ?: run {
                val appContext = context.applicationContext
                try {
                    createEncryptedPrefs(appContext).also { instance = it }
                } catch (e: Exception) {
                    reset(appContext)
                    createEncryptedPrefs(appContext).also { instance = it }
                }
            }
        }
    }

    internal fun reset(context: Context) {
        val appContext = context.applicationContext
        instance = null
        runCatching {
            appContext.deleteSharedPreferences(PREFS_FILE_NAME)
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            if (keyStore.containsAlias("_androidx_security_master_key_")) {
                keyStore.deleteEntry("_androidx_security_master_key_")
            }
        }
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }
}
```

### `app/src/main/java/com/example/KasaApplication.kt`
```kotlin
package com.example

import android.app.Application
import android.content.Context
import android.util.Log
import com.example.core.CrashReporter
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestoreSettings
import java.io.File

class KasaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initFirebaseAndFirestore()
        CrashReporter.init(this)
        val crashFile = File(filesDir, "crash.txt")
        val currentHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (currentHandler !is CrashApplicationHandler) {
            Thread.setDefaultUncaughtExceptionHandler(
                CrashApplicationHandler(applicationContext, crashFile, currentHandler)
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun initFirebaseAndFirestore() {
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
            if (FirebaseApp.getApps(this).isNotEmpty()) {
                FirebaseFirestore.getInstance().firestoreSettings = firestoreSettings {
                    isPersistenceEnabled = true
                }
            }
        }.onFailure { err ->
            Log.w("KasaApplication", "Firebase/Firestore initialization skipped: ${err.message}")
        }
    }
}

private class CrashApplicationHandler(
    private val appContext: Context,
    private val crashFile: File,
    private val previousHandler: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        runCatching {
            android.util.Log.e("CrashApplicationHandler", "Uncaught exception", throwable)
            if (FirebaseApp.getApps(appContext).isNotEmpty()) {
                com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance().recordException(throwable)
            }
            crashFile.writeText(android.util.Log.getStackTraceString(throwable))
        }
        if (previousHandler != null) {
            previousHandler.uncaughtException(thread, throwable)
        } else {
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }
}
```

### `app/src/main/java/com/example/data/sync/FirebaseSyncManager.kt`
```kotlin
package com.example.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.core.CrashReporter
import com.example.data.OperationType
import com.example.data.handleFirestoreError
import com.example.data.local.KasaDatabase
import com.example.data.local.ProductCategory
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.random.Random

private const val TAG = "FirebaseSyncManager"

data class SyncReport(
    val syncedCustomers: Int,
    val syncedProducts: Int,
    val syncedSales: Int,
    val syncedPayments: Int,
    val syncedExpenses: Int
) {
    val totalSynced: Int
        get() = syncedCustomers + syncedProducts + syncedSales + syncedPayments + syncedExpenses
}

/**
 * Client record for cash vault drops.
 * Zero plaintext OTP or secret hash is stored in documents.
 */
data class CashDropRecord(
    val id: String,
    val amount: Double,
    val currency: String,
    val status: String, // pending, confirmed, locked, expired
    val agentName: String = "",
    val note: String = "",
    val attempts: Int = 0,
    val createdAtMillis: Long = 0L,
    val confirmedAtMillis: Long? = null,
    val expiresAtMillis: Long? = null
)

data class CashDropCreationResult(
    val dropId: String,
    val plainOtp: String,
    val expiresAt: String
)

data class ChatMessageRecord(
    val id: String,
    val senderRole: String, // OWNER or AGENT
    val senderName: String,
    val text: String,
    val createdAtMillis: Long
)

class FirebaseSyncManager(
    private val context: Context,
    private val localDb: KasaDatabase
) {
    private fun getAuthOrNull(): FirebaseAuth? = runCatching {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        if (FirebaseApp.getApps(context).isEmpty()) return@runCatching null
        FirebaseAuth.getInstance()
    }.onFailure { err ->
        CrashReporter.logBreadcrumb(TAG, "FirebaseAuth unavailable: ${err.message}")
    }.getOrNull()

    private fun getFirestoreOrNull(): FirebaseFirestore? = runCatching {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        if (FirebaseApp.getApps(context).isEmpty()) return@runCatching null
        FirebaseFirestore.getInstance()
    }.onFailure { err ->
        CrashReporter.logBreadcrumb(TAG, "FirebaseFirestore unavailable: ${err.message}")
    }.getOrNull()

    private fun getFunctionsOrNull(): FirebaseFunctions? = runCatching {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        if (FirebaseApp.getApps(context).isEmpty()) return@runCatching null
        FirebaseFunctions.getInstance()
    }.onFailure { err ->
        CrashReporter.logBreadcrumb(TAG, "FirebaseFunctions unavailable: ${err.message}")
    }.getOrNull()

    fun isOnline(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching false
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    fun isFirebaseAvailable(): Boolean = getAuthOrNull() != null && getFirestoreOrNull() != null

    fun isCloudSignedIn(): Boolean = runCatching { getAuthOrNull()?.currentUser != null }.getOrDefault(false)

    suspend fun getActiveShopId(): String? = try {
        val user = getAuthOrNull()?.currentUser ?: return null
        val token = user.getIdToken(false).await()
        var shopId = token.claims["shopId"] as? String
        if (shopId.isNullOrBlank() && isOnline()) {
            val freshToken = user.getIdToken(true).await()
            shopId = freshToken.claims["shopId"] as? String
        }
        shopId
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CrashReporter.logBreadcrumb(TAG, "getActiveShopId skipped: ${e.message}")
        null
    }

    private fun mapFunctionsError(e: Throwable): String {
        if (e is FirebaseFunctionsException) {
            return when (e.code) {
                FirebaseFunctionsException.Code.INVALID_ARGUMENT -> "Code OTP incorrect. Veuillez réessayer."
                FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> "Dépôt verrouillé : 5 tentatives échouées."
                FirebaseFunctionsException.Code.DEADLINE_EXCEEDED -> "Le code OTP a expiré (validité 5 minutes dépassée)."
                FirebaseFunctionsException.Code.PERMISSION_DENIED -> "Accès refusé : Seul le propriétaire peut confirmer un versement d'un agent tiers."
                FirebaseFunctionsException.Code.FAILED_PRECONDITION -> e.message ?: "Le versement n'est plus en attente."
                FirebaseFunctionsException.Code.NOT_FOUND -> "Versement introuvable."
                FirebaseFunctionsException.Code.UNAVAILABLE -> "Service de fonctions indisponible ou hors-ligne."
                else -> e.message ?: "Une erreur est survenue lors de l'opération."
            }
        }
        return e.localizedMessage ?: "Erreur de communication avec le serveur."
    }

    fun observeCashDrops(): Flow<List<CashDropRecord>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val user = getAuthOrNull()?.currentUser
            val db = if (user != null) getFirestoreOrNull() else null
            val shopId = getActiveShopId()
            if (user == null || db == null || shopId == null) {
                trySend(emptyList())
                close()
                return@callbackFlow
            }

            val path = "shops/$shopId/cash_drops"
            registration = db.collection("shops").document(shopId)
                .collection("cash_drops")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, path)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        runCatching {
                            val amount = (doc.get("amount") as? Number)?.toDouble() ?: return@runCatching null
                            val currency = (doc.get("currency") as? String) ?: "USD"
                            val status = (doc.get("status") as? String) ?: "pending"
                            val agentName = (doc.get("agentName") as? String) ?: "Agent"
                            val note = (doc.get("note") as? String) ?: ""
                            val attempts = (doc.get("attempts") as? Number)?.toInt() ?: 0
                            val createdAt = (doc.get("createdAt") as? Timestamp)?.toDate()?.time
                                ?: System.currentTimeMillis()
                            val confirmedAt = (doc.get("confirmedAt") as? Timestamp)?.toDate()?.time
                            val expiresAt = (doc.get("expiresAt") as? Timestamp)?.toDate()?.time

                            CashDropRecord(
                                id = doc.id,
                                amount = amount,
                                currency = currency,
                                status = status,
                                agentName = agentName,
                                note = note,
                                attempts = attempts,
                                createdAtMillis = createdAt,
                                confirmedAtMillis = confirmedAt,
                                expiresAtMillis = expiresAt
                            )
                        }.getOrNull()
                    } ?: emptyList()
                    trySend(list)
                }
        } catch (t: Throwable) {
            CrashReporter.logBreadcrumb(TAG, "observeCashDrops running in local-only mode: ${t.message}")
            trySend(emptyList())
            close()
        }
        awaitClose {
            runCatching { registration?.remove() }
        }
    }

    suspend fun createCashDrop(
        amount: Double,
        currency: String,
        agentName: String,
        note: String
    ): Result<CashDropCreationResult> = withContext(Dispatchers.IO) {
        if (!isOnline()) return@withContext Result.failure(IllegalStateException("Appareil hors ligne. Connexion requise pour créer un versement."))
        val user = getAuthOrNull()?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Connexion Google requise."))
        val functions = getFunctionsOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Cloud Functions indisponible."))
        val shopId = getActiveShopId()
            ?: return@withContext Result.failure(IllegalStateException("Boutique non assignée. En attente de validation du propriétaire."))

        try {
            val callable = functions.getHttpsCallable("createCashDrop")
            val data = hashMapOf(
                "amount" to amount,
                "currency" to currency,
                "note" to note.trim().take(200)
            )
            val result = callable.call(data).await()
            val dataMap = result.getData() as? Map<*, *>
                ?: return@withContext Result.failure(IllegalStateException("Réponse serveur inattendue."))

            val dropId = (dataMap["dropId"] as? String) ?: ""
            val plainOtp = (dataMap["plainOtp"] as? String) ?: ""
            val expiresAt = (dataMap["expiresAt"] as? String) ?: ""

            Result.success(CashDropCreationResult(dropId, plainOtp, expiresAt))
        } catch (e: Exception) {
            val friendlyMsg = mapFunctionsError(e)
            CrashReporter.logBreadcrumb(TAG, "createCashDrop error: $friendlyMsg")
            Result.failure(Exception(friendlyMsg, e))
        }
    }

    suspend fun confirmCashDropWithOtp(dropId: String, enteredOtp: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (!isOnline()) return@withContext Result.failure(IllegalStateException("Appareil hors ligne. Connexion requise pour valider le versement."))
            val user = getAuthOrNull()?.currentUser
                ?: return@withContext Result.failure(IllegalStateException("Connexion Google requise."))
            val functions = getFunctionsOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Cloud Functions indisponible."))
            val shopId = getActiveShopId()
                ?: return@withContext Result.failure(IllegalStateException("Boutique non assignée. En attente de validation."))

            try {
                val callable = functions.getHttpsCallable("confirmCashDrop")
                val data = hashMapOf(
                    "dropId" to dropId,
                    "enteredOtp" to enteredOtp.trim()
                )
                callable.call(data).await()
                Result.success(Unit)
            } catch (e: Exception) {
                val friendlyMsg = mapFunctionsError(e)
                CrashReporter.logBreadcrumb(TAG, "confirmCashDrop error: $friendlyMsg")
                Result.failure(Exception(friendlyMsg, e))
            }
        }

    fun observeChatMessages(): Flow<List<ChatMessageRecord>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val user = getAuthOrNull()?.currentUser
            val db = if (user != null) getFirestoreOrNull() else null
            val shopId = getActiveShopId()
            if (user == null || db == null || shopId == null) {
                trySend(emptyList())
                close()
                return@callbackFlow
            }

            val path = "shops/$shopId/chat_messages"
            registration = db.collection("shops").document(shopId)
                .collection("chat_messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, path)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        runCatching {
                            val role = (doc.get("senderRole") as? String) ?: "AGENT"
                            val name = (doc.get("senderName") as? String) ?: role
                            val text = (doc.get("text") as? String) ?: return@runCatching null
                            val createdAt = (doc.get("createdAt") as? Timestamp)?.toDate()?.time
                                ?: System.currentTimeMillis()
                            ChatMessageRecord(
                                id = doc.id,
                                senderRole = role,
                                senderName = name,
                                text = text,
                                createdAtMillis = createdAt
                            )
                        }.getOrNull()
                    } ?: emptyList()
                    trySend(list)
                }
        } catch (t: Throwable) {
            CrashReporter.logBreadcrumb(TAG, "observeChatMessages: ${t.message}")
            trySend(emptyList())
            close()
        }
        awaitClose {
            runCatching { registration?.remove() }
        }
    }

    suspend fun sendChatMessage(
        senderRole: String,
        senderName: String,
        text: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isOnline()) return@withContext Result.failure(IllegalStateException("Mode hors-ligne · Enregistré localement"))
        val user = getAuthOrNull()?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Non connecté à Google"))
        val db = getFirestoreOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Cloud indisponible"))
        val shopId = getActiveShopId()
            ?: return@withContext Result.failure(IllegalStateException("Boutique non assignée"))

        val msgId = "msg_${System.currentTimeMillis()}_${Random.nextInt(100, 999)}"
        val path = "shops/$shopId/chat_messages/$msgId"
        try {
            val cleanText = text.trim()
            require(cleanText.isNotEmpty()) { "Message vide" }
            db.collection("shops").document(shopId)
                .collection("chat_messages").document(msgId)
                .set(
                    mapOf(
                        "senderId" to user.uid,
                        "senderRole" to if (senderRole == "OWNER") "OWNER" else "AGENT",
                        "senderName" to senderName.trim().ifBlank { senderRole }.take(80),
                        "text" to cleanText.take(1000),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun syncPendingData(): Result<SyncReport> = withContext(Dispatchers.IO) {
        if (!isOnline()) {
            return@withContext Result.failure(IllegalStateException("Appareil hors ligne — mode Local-only actif (Room)."))
        }
        if (!isFirebaseAvailable()) {
            return@withContext Result.failure(IllegalStateException("Firebase indisponible — fonctionnement en mode Local-only."))
        }
        val user = getAuthOrNull()?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Non authentifié"))
        val db = getFirestoreOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Firebase indisponible — fonctionnement en mode Local-only."))
        val shopId = getActiveShopId()
            ?: return@withContext Result.failure(IllegalStateException("Boutique non assignée. En attente d'approbation."))

        var currentPath = "shops/$shopId"
        try {
            val shopDoc = db.collection("shops").document(shopId)

            val unsyncedCustomers = localDb.customerDao().getUnsynced()
            for (c in unsyncedCustomers) {
                val docRef = shopDoc.collection("customers").document("cust_${c.id}")
                currentPath = docRef.path
                val exists = docRef.get().await().exists()
                if (exists) {
                    docRef.update(
                        mapOf(
                            "name" to c.name.take(120),
                            "phone" to c.phone.take(40),
                            "address" to c.address.take(200),
                            "gpsLat" to c.gpsLat,
                            "gpsLng" to c.gpsLng,
                            "source" to c.source.take(50),
                            "loyaltyPoints" to c.loyaltyPoints,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to c.id,
                            "name" to c.name.take(120),
                            "phone" to c.phone.take(40),
                            "address" to c.address.take(200),
                            "gpsLat" to c.gpsLat,
                            "gpsLng" to c.gpsLng,
                            "source" to c.source.take(50),
                            "loyaltyPoints" to c.loyaltyPoints,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (unsyncedCustomers.isNotEmpty()) {
                localDb.customerDao().markSynced(unsyncedCustomers.map { it.id })
            }

            val unsyncedProducts = localDb.productDao().getUnsynced()
            for (p in unsyncedProducts) {
                val safeCategory = if (p.category in ProductCategory.ALL) p.category else ProductCategory.CUISINE
                val docRef = shopDoc.collection("products").document("prod_${p.id}")
                currentPath = docRef.path
                val exists = docRef.get().await().exists()
                if (exists) {
                    docRef.update(
                        mapOf(
                            "name" to p.name.take(120),
                            "category" to safeCategory,
                            "costUsd" to p.costUsd,
                            "costCdf" to p.costCdf,
                            "priceUsd" to p.priceUsd,
                            "priceCdf" to p.priceCdf,
                            "stockQuantity" to p.stockQuantity,
                            "videoUrl" to p.videoUrl.take(500),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to p.id,
                            "name" to p.name.take(120),
                            "category" to safeCategory,
                            "costUsd" to p.costUsd,
                            "costCdf" to p.costCdf,
                            "priceUsd" to p.priceUsd,
                            "priceCdf" to p.priceCdf,
                            "stockQuantity" to p.stockQuantity,
                            "videoUrl" to p.videoUrl.take(500),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (unsyncedProducts.isNotEmpty()) {
                localDb.productDao().markSynced(unsyncedProducts.map { it.id })
            }

            val unsyncedSales = localDb.saleDao().getUnsynced()
            for (s in unsyncedSales) {
                val docRef = shopDoc.collection("sales").document("sale_${s.id}")
                currentPath = docRef.path
                val exists = docRef.get().await().exists()
                if (exists) {
                    docRef.update(
                        mapOf(
                            "paidAmount" to s.paidAmount,
                            "remainingAmount" to s.remainingAmount,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to s.id,
                            "amount" to s.totalPrice,
                            "currency" to if (s.currency in listOf("USD", "CDF")) s.currency else "USD",
                            "customerId" to s.customerId,
                            "productId" to s.productId,
                            "customerName" to s.customerName.take(120),
                            "productName" to s.productName.take(120),
                            "customerSource" to s.customerSource.take(50),
                            "type" to s.type,
                            "quantity" to s.quantity,
                            "totalPrice" to s.totalPrice,
                            "profitAmount" to s.profitAmount,
                            "paidAmount" to s.paidAmount,
                            "remainingAmount" to s.remainingAmount,
                            "dueDate" to s.dueDate,
                            "signaturePath" to s.signaturePath.take(300),
                            "isGiveawayEntry" to s.isGiveawayEntry,
                            "dayKey" to s.dayKey,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (unsyncedSales.isNotEmpty()) {
                localDb.saleDao().markSynced(unsyncedSales.map { it.id })
            }

            val unsyncedPayments = localDb.paymentDao().getUnsynced()
            for (pay in unsyncedPayments) {
                val docRef = shopDoc.collection("installments").document("inst_${pay.id}")
                currentPath = docRef.path
                if (!docRef.get().await().exists()) {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to pay.id,
                            "saleId" to pay.saleId,
                            "customerName" to pay.customerName.take(120),
                            "amount" to pay.amount,
                            "discountApplied" to pay.discountApplied,
                            "currency" to if (pay.currency in listOf("USD", "CDF")) pay.currency else "USD",
                            "dayKey" to pay.dayKey,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (unsyncedPayments.isNotEmpty()) {
                localDb.paymentDao().markSynced(unsyncedPayments.map { it.id })
            }

            val unsyncedExpenses = localDb.expenseDao().getUnsynced()
            for (exp in unsyncedExpenses) {
                val docRef = shopDoc.collection("expenses").document("exp_${exp.id}")
                currentPath = docRef.path
                if (!docRef.get().await().exists()) {
                    docRef.set(
                        mapOf(
                            "userId" to user.uid,
                            "localId" to exp.id,
                            "title" to exp.title.take(200),
                            "amount" to exp.amount,
                            "currency" to if (exp.currency in listOf("USD", "CDF")) exp.currency else "USD",
                            "dayKey" to exp.dayKey,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            if (unsyncedExpenses.isNotEmpty()) {
                localDb.expenseDao().markSynced(unsyncedExpenses.map { it.id })
            }

            Result.success(
                SyncReport(
                    syncedCustomers = unsyncedCustomers.size,
                    syncedProducts = unsyncedProducts.size,
                    syncedSales = unsyncedSales.size,
                    syncedPayments = unsyncedPayments.size,
                    syncedExpenses = unsyncedExpenses.size
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }
}
```

### `SyncWorker.kt`
```text
غير موجود في المشروع (لا يوجد SyncWorker.kt ولا تبعية WorkManager).
```

### `firestore.rules`
```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    function isAuthenticated() {
      return request.auth != null;
    }
    
    function getUserShopId() {
      return request.auth.token.shopId;
    }
    
    function getUserRole() {
      return request.auth.token.role;
    }
    
    function isOwner(shopId) {
      return isAuthenticated() && getUserShopId() == shopId && getUserRole() == 'owner';
    }
    
    function isAgent(shopId) {
      return isAuthenticated() && getUserShopId() == shopId && getUserRole() == 'agent';
    }

    function isShopMember(shopId) {
      return isAuthenticated() && getUserShopId() == shopId && (getUserRole() == 'owner' || getUserRole() == 'agent');
    }

    match /{document=**} {
      allow read, write: if false;
    }

    match /shops/{shopId} {
      allow read: if isShopMember(shopId);
      allow write: if isOwner(shopId);

      // Explicit block for users: readable only by that user, role fields never client-writable
      match /users/{uid} {
        allow read: if isAuthenticated() && request.auth.uid == uid;
        allow write: if false; // Role and custom claims are assigned only via Admin SDK / Cloud Functions
      }

      // Explicit block for customers
      match /customers/{customerId} {
        allow read: if isShopMember(shopId);
        allow create: if isShopMember(shopId)
          && request.resource.data.name is string && request.resource.data.name.size() > 0 && request.resource.data.name.size() <= 120
          && (!('phone' in request.resource.data) || (request.resource.data.phone is string && request.resource.data.phone.size() <= 40))
          && (!('address' in request.resource.data) || (request.resource.data.address is string && request.resource.data.address.size() <= 200))
          && (!('source' in request.resource.data) || (request.resource.data.source is string && request.resource.data.source.size() <= 50));
        allow update: if isOwner(shopId)
          && request.resource.data.name is string && request.resource.data.name.size() <= 120;
        allow delete: if isOwner(shopId);
      }

      // Sales: agent reads only own docs; owner reads all; create requires userId == request.auth.uid, amount number > 0, currency in ["USD","CDF"], hasOnly
      match /sales/{saleId} {
        allow read: if isOwner(shopId) || (isAgent(shopId) && resource.data.userId == request.auth.uid);
        allow create: if isShopMember(shopId) 
          && request.resource.data.userId == request.auth.uid
          && request.resource.data.amount is number
          && request.resource.data.amount > 0
          && request.resource.data.currency in ['USD', 'CDF']
          && request.resource.data.keys().hasAll(['userId', 'amount', 'currency'])
          && request.resource.data.keys().hasOnly([
            'userId', 'amount', 'currency', 'localId', 'customerId', 'productId',
            'customerName', 'productName', 'customerSource', 'type', 'quantity',
            'totalPrice', 'profitAmount', 'paidAmount', 'remainingAmount', 'dueDate',
            'signaturePath', 'isGiveawayEntry', 'dayKey', 'createdAt', 'updatedAt'
          ])
          && (!('customerName' in request.resource.data) || (request.resource.data.customerName is string && request.resource.data.customerName.size() <= 120))
          && (!('productName' in request.resource.data) || (request.resource.data.productName is string && request.resource.data.productName.size() <= 120))
          && (!('type' in request.resource.data) || (request.resource.data.type in ['CASH', 'INSTALLMENT', 'PROMISE']))
          && (!('signaturePath' in request.resource.data) || (request.resource.data.signaturePath is string && request.resource.data.signaturePath.size() <= 300));
        allow update, delete: if isOwner(shopId);
      }

      match /products/{productId} {
        allow read: if isShopMember(shopId);
        allow create, update: if isOwner(shopId)
          && request.resource.data.name is string && request.resource.data.name.size() <= 120;
        allow delete: if isOwner(shopId);
      }

      // Expenses: agent reads only own docs; owner reads all; create requires userId == request.auth.uid, amount number > 0, currency in ["USD","CDF"], hasOnly
      match /expenses/{expenseId} {
        allow read: if isOwner(shopId) || (isAgent(shopId) && resource.data.userId == request.auth.uid);
        allow create: if isShopMember(shopId) 
          && request.resource.data.userId == request.auth.uid
          && request.resource.data.amount is number
          && request.resource.data.amount > 0
          && request.resource.data.currency in ['USD', 'CDF']
          && request.resource.data.keys().hasAll(['userId', 'amount', 'currency'])
          && request.resource.data.keys().hasOnly(['userId', 'amount', 'currency', 'localId', 'title', 'dayKey', 'createdAt', 'updatedAt'])
          && (!('title' in request.resource.data) || (request.resource.data.title is string && request.resource.data.title.size() <= 200));
        allow update, delete: if isOwner(shopId);
      }

      // Installments: agents read/create/update only docs where userId == request.auth.uid, never delete; owner full access
      match /installments/{installmentId} {
        allow read: if isOwner(shopId) || (isAgent(shopId) && resource.data.userId == request.auth.uid);
        allow create: if isShopMember(shopId) 
          && request.resource.data.userId == request.auth.uid
          && request.resource.data.amount is number
          && request.resource.data.amount > 0
          && (!('currency' in request.resource.data) || request.resource.data.currency in ['USD', 'CDF']);
        allow update: if isOwner(shopId) || (isAgent(shopId) && resource.data.userId == request.auth.uid && request.resource.data.userId == request.auth.uid);
        allow delete: if isOwner(shopId); // Agents NEVER delete installments
      }

      // Leads: agents read/create/update only docs where userId == request.auth.uid, never delete; owner full access
      match /leads/{leadId} {
        allow read: if isOwner(shopId) || (isAgent(shopId) && resource.data.userId == request.auth.uid);
        allow create: if isShopMember(shopId)
          && request.resource.data.userId == request.auth.uid
          && (!('name' in request.resource.data) || (request.resource.data.name is string && request.resource.data.name.size() <= 120))
          && (!('phone' in request.resource.data) || (request.resource.data.phone is string && request.resource.data.phone.size() <= 40));
        allow update: if isOwner(shopId) || (isAgent(shopId) && resource.data.userId == request.auth.uid && request.resource.data.userId == request.auth.uid);
        allow delete: if isOwner(shopId);
      }

      match /chat_messages/{messageId} {
        allow read: if isShopMember(shopId);
        allow create: if isShopMember(shopId)
          && request.resource.data.senderId == request.auth.uid
          && request.resource.data.text is string && request.resource.data.text.size() <= 1000;
        allow update, delete: if isOwner(shopId);
      }

      // Cash drops: read only for the shop owner, or the agent whose uid == resource.data.userId; write: false
      match /cash_drops/{dropId} {
        allow read: if isOwner(shopId) || (isAgent(shopId) && resource.data.userId == request.auth.uid);
        allow write: if false; // All creation and confirmation handled via Cloud Functions
      }

      // Cash drop secrets: no client access
      match /cash_drop_secrets/{secretId} {
        allow read, write: if false; // No client access to secrets
      }

      // Audit logs: owner read only, no client write
      match /audit_logs/{logId} {
        allow read: if isOwner(shopId);
        allow write: if false; // Cloud Functions only
      }
    }
  }
}
```

---

## 5. ملف الاختبارات `ExampleRobolectricTest.kt` (حالة كل من الـ 12 اختباراً)

1. `read string from context` — **مفعّل**
2. `default_web_client_id enables google sign in safely when provisioned` — **مفعّل**
3. `mainActivity launches directly to dashboard and navigates all routes without crash` — **معطّل (`@Ignore`)**: يفتح `MainActivity` عبر `composeRule` ثم `KasaViewModel` -> `KasaDatabase` ومكتبة SQLCipher الأصلية غير متاحة على JVM.
4. `existing room records are preserved and financial protections remain enforced` — **معطّل (`@Ignore`)**: يستدعي `KasaDatabase.getInstance(context)` الذي يحمّل SQLCipher (`UnsatisfiedLinkError` على JVM).
5. `room enum converters fall back safely without throwing on legacy values` — **مفعّل**
6. `dual currency transactionDao keeps usd and cdf ledgers strictly separated` — **معطّل (`@Ignore`)**: يستدعي `AppDatabase.getDatabase(context)` الذي يحمّل SQLCipher (`UnsatisfiedLinkError` على JVM).
7. `crashReporter initializes and handles non fatal errors safely without crashing` — **مفعّل**
8. `crash txt viewer shows trace and clear button deletes crash file` — **معطّل (`@Ignore`)**: يفتح `MainActivity` عبر `composeRule` وعند النقر على `clear_crash_button` يُعاد إنشاء `MainActivity` وتفتح `KasaDatabase` (SQLCipher).
9. `scanner normalizes arabic digits and matches catalog products accurately` — **مفعّل**
10. `fileProvider resolves images cache path for scan camera capture` — **مفعّل**
11. `ledgerCsvExporter formats hamada group dual currency accounting csv with escaping` — **مفعّل**
12. `scanVM multi-select and batch editing updates selected lines and preserves unselected` — **مفعّل**

---

## 6. قائمة استعلامات `is_synced` في `KasaDao.kt` (النص الحرفي)

```kotlin
    @Query("SELECT * FROM customers WHERE is_synced = 0")
    suspend fun getUnsynced(): List<CustomerEntity>

    @Query("UPDATE customers SET loyalty_points = loyalty_points + :pointsDelta, is_synced = 0, updated_at = :updatedAt WHERE id = :customerId")
    suspend fun addLoyaltyPoints(customerId: Long, pointsDelta: Int, updatedAt: Long)

    @Query("UPDATE customers SET status = 'ACTIVE', is_synced = 0, updated_at = :updatedAt WHERE id = :customerId AND status = 'POTENTIAL'")
    suspend fun promotePotentialToActive(customerId: Long, updatedAt: Long)

    @Query("UPDATE customers SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("SELECT * FROM products WHERE is_synced = 0")
    suspend fun getUnsynced(): List<ProductEntity>

    @Query("UPDATE products SET stock_quantity = :newStock, is_synced = 0, updated_at = :updatedAt WHERE id = :productId")
    suspend fun updateStock(productId: Long, newStock: Int, updatedAt: Long)

    @Query("UPDATE products SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("SELECT * FROM sales WHERE is_synced = 0")
    suspend fun getUnsynced(): List<SaleEntity>

    @Query("UPDATE sales SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("SELECT * FROM payments WHERE is_synced = 0")
    suspend fun getUnsynced(): List<PaymentEntity>

    @Query("UPDATE payments SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("SELECT * FROM expenses WHERE is_synced = 0")
    suspend fun getUnsynced(): List<ExpenseEntity>

    @Query("UPDATE expenses SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("SELECT * FROM chat_messages WHERE is_synced = 0")
    suspend fun getUnsynced(): List<ChatEntity>

    @Query("UPDATE chat_messages SET is_synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)
```

---

## 7. نتائج البند ب (التحقق من المزامنة)

1. **أين يُرفع كل عنصر غير متزامن (`is_synced = 0`) إلى Firestore؟**
   في دالة `syncPendingData()` داخل `FirebaseSyncManager` (`app/src/main/java/com/example/data/sync/FirebaseSyncManager.kt`، الأسطر 363–569)، عبر `KasaOfflineRepository.syncNow()` التي يستدعيها `KasaViewModel.syncToCloud()`:
   - العملاء (`customerDao().getUnsynced()`) -> `shops/{shopId}/customers/cust_{id}`
   - المنتجات (`productDao().getUnsynced()`) -> `shops/{shopId}/products/prod_{id}`
   - المبيعات (`saleDao().getUnsynced()`) -> `shops/{shopId}/sales/sale_{id}`
   - الدفعات (`paymentDao().getUnsynced()`) -> `shops/{shopId}/installments/inst_{id}`
   - المصروفات (`expenseDao().getUnsynced()`) -> `shops/{shopId}/expenses/exp_{id}`
   - (ملاحظة: `chatDao().getUnsynced()` موجود في `KasaDao.kt` لكن `syncPendingData()` لا يرفعه تلقائياً؛ رسائل الدردشة تُرسل لحظياً عبر `FirebaseSyncManager.sendChatMessage()`).

2. **هل يُعلَّم `is_synced = 1` فقط بعد نجاح الرفع، ويبقى `0` عند الفشل أو انقطاع الإنترنت؟**
   نعم؛ لكل جدول يُستدعى `markSynced(...)` فقط بعد انتهاء حلقة `.await()` لجميع عناصر ذلك الجدول. عند انقطاع الإنترنت أو عدم المصادقة تعود الدالة مبكراً بـ `Result.failure` ولا تُحدّث `is_synced`، وعند فشل أي عنصر في منتصف حلقة جدول ما ينتقل التنفيذ إلى `catch` ولا يُعلَّم ذلك الجدول بـ `is_synced = 1` (بينما الجداول السابقة التي أتمّت الرفع بنجاح فقط هي التي عُلّمت).

3. **إذا لم يكن Firebase متاحاً (لا `google-services.json` أو لا مستخدم مسجّل) هل يعمل التطبيق محلياً دون استثناء؟**
   نعم لطبقة التهيئة والبيانات المحلية: جميع استدعاءات `FirebaseApp` / `FirebaseAuth` / `FirebaseFirestore` / `FirebaseFunctions` / `FirebaseCrashlytics` في `KasaApplication` و`AppCheckHelper` و`CrashReporter` و`AuthManager` و`UserClaims` و`FirebaseSyncManager` و`FirestoreErrorHandler` محمية بفحص `FirebaseApp.getApps(context)` وداخل `runCatching`/`try-catch`، ويعمل التطبيق على Room محلياً. (استدعاء `Firebase.ai` في `KasaAiManager` و`ScanReport.kt` كسول ولا يُنفذ إلا عند فتح المستخدم لميزات الذكاء الاصطناعي، وهي محمية داخل كتل `try-catch`).

4. **هل يُجدول `SyncWorker` بشرط وجود اتصال بالشبكة؟**
   لا يوجد `SyncWorker` ولا تبعية `WorkManager` في المشروع أصلاً؛ المزامنة يدوية عبر `KasaViewModel.syncToCloud()` الذي يفحص `isOnline()` أولاً.

5. **مقارنة المجموعات في الكود مع `firestore.rules` (عدم التطابق والقيود):**
   - `shops/{shopId}/customers/{id}`: الـ `create` مسموح لـ `isShopMember` (صاحب أو وكيل)، لكن `allow update` محصور على `isOwner(shopId)` فقط؛ لذا إذا عدّل وكيل (`agent`) عميلاً مرفوعاً مسبقاً ستُرفض عملية `update` بـ `PERMISSION_DENIED`.
   - `shops/{shopId}/products/{id}`: `create, update` محصوران على `isOwner(shopId)` فقط؛ لذا أي وكيل (`agent`) يحاول مزامنة منتجات أو نقص المخزون بعد البيع سيحصل على `PERMISSION_DENIED`.
   - `shops/{shopId}/sales/{id}`: الـ `create` يطابق الحقول في `hasOnly` بشرط `amount > 0`، لكن `allow update` محصور على `isOwner(shopId)` فقط؛ لذا إذا استلم وكيل (`agent`) دفعة قسط لاحقة وتغيّر `paidAmount`/`remainingAmount` فسيُرفض تحديث البيع عند المزامنة.
   - `shops/{shopId}/installments/{id}` (دفعات الأقساظ): الكود يرفع إلى `installments` والقاعدة تسمح بـ `create` لـ `isShopMember` بشرط `amount > 0` (`update` غير مستخدم في الكود لأنه يتخطى الوثيقة إذا وُجدت).
   - `shops/{shopId}/expenses/{id}`: الحقول في الكود تطابق `hasAll`/`hasOnly` في القاعدة وتسمح بـ `create` لـ `isShopMember` بشرط `amount > 0`.
   - `shops/{shopId}/chat_messages/{id}`: يطابق `senderId == request.auth.uid` وطول `text <= 1000`.
   - قيد عام على كل المجموعات: تشترط القواعد وجود Custom Claims (`request.auth.token.shopId == shopId` و`request.auth.token.role` = `'owner'` أو `'agent'`).

6. **ما اسم قاعدة بيانات Firestore المستخدمة (`dbId`) وما المطلوب خارج الكود؟**
   - الكود يستخدم `FirebaseFirestore.getInstance()` بدون معامل في `FirebaseSyncManager.kt` و`KasaApplication.kt`، أي قاعدة **`(default)`** (ملاحظة: يوجد في `firebase_applet_config.xml` قيمة `firestore_database_id` باسم `ai-studio-android-kasaaias-f502b3ec-d875-422e-b840-3deca7513d2b` بينما `app/google-services.json` يشير لمشروع `kasa-nova-app`).
   - المطلوب ضبطه خارج الكود:
     1. ملف `app/google-services.json` الصحيح (وسر `GOOGLE_SERVICES_JSON` في GitHub Secrets عند عدم تضمينه).
     2. تفعيل مزوّد Google Sign-In وإضافة بصمات `SHA-1` و`SHA-256` في Firebase Console.
     3. إنشاء قاعدة Firestore `(default)` ونشر `firestore.rules` عليها.
     4. نشر Cloud Functions (`createCashDrop`, `confirmCashDrop`) ومنح Custom Claims (`shopId`, `role`) لحسابات المستخدمين.
     5. ضبط App Check في Firebase Console إذا تم تفعيل فرضه.

---

## 8. الملفات المعدّلة في هذه الجولة وما لم يتم التحقق منه

- **الملفات المغيّرة في هذه الجولة:**
  - `app/src/main/java/com/example/core/DbSafety.kt`: إعادة نوع إرجاع `getOrCreateDeviceEncryptionKey(context)` إلى `Pair<ByteArray, String>` مع الإبقاء على `getPassphraseHex` و`getPassphraseBytes` و`passphrase` و`quarantine`.
  - `app/src/test/java/com/example/ExampleRobolectricTest.kt`: إبقاء `@Ignore` فقط على الاختبارات الـ 4 التي تفتح SQLCipher (`KasaDatabase` / `AppDatabase` / `MainActivity`) وإعادة تفعيل الاختبارات الـ 8 الأخرى دون تعديل أي assertion.
  - `VERIFICATION_REPORT.md`: إنشاء ملف التقرير الحرفي المطلوب في جذر المشروع.

- **نتيجة `:app:testDebugUnitTest` بعد إعادة تفعيل الاختبارات الـ 8:**
  - `gradle :app:testDebugUnitTest --no-daemon`: `BUILD SUCCESSFUL`
  - `TEST-com.example.ExampleRobolectricTest.xml`: `tests="12" skipped="4" failures="0" errors="0"` (نجحت الاختبارات الـ 8 المفعّلة وتُخطّيت الـ 4 المعطّلة بـ `@Ignore`).

- **ما لم يتم التحقق منه ("لم أتحقق"):**
  - لم أتحقق من تشغيل التطبيق فعلياً على جهاز Android حقيقي أو محاكي أو من الاختبارات الـ 4 المعطّلة بـ `@Ignore`.
  - لم أتحقق من تنفيذ سير عمل `.github/workflows/main.yml` على خوادم GitHub Actions.
