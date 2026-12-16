package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.auth.hasGoogleSignInConfig
import com.example.auth.resolveDefaultWebClientId
import com.example.core.AppCheckProviderInstaller
import com.example.core.configureAppCheck
import com.example.core.getAppCheckDiagnostics
import com.example.core.resetAppCheckStateForTest
import com.example.data.firebase.KasaFirebaseService
import com.example.data.local.KasaDatabase
import com.example.data.sync.FirebaseSyncManager
import com.example.domain.FirebaseWhatsAppGateway
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class AppCheckIntegrationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        resetAppCheckStateForTest()
        KasaDatabase.resetForTest()
    }

    @After
    fun tearDown() {
        resetAppCheckStateForTest()
        KasaDatabase.resetForTest()
    }

    private fun ensureTestFirebaseAppInitialized(): FirebaseApp {
        val existing = FirebaseApp.getApps(context).firstOrNull()
        if (existing != null) return existing
        return FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setApplicationId("1:525873442066:android:c07c28c4fa06af254017cb")
                .setProjectId("kasa-nova-app")
                .setApiKey("test-api-key-not-live")
                .build()
        )
    }

    @Test
    fun debugBuild_installsDebugProviderAndCommitsIntentTokenSynchronously() {
        val app = ensureTestFirebaseAppInitialized()
        assertTrue(BuildConfig.DEBUG)
        assertEquals("com.aistudio.kasanova.hmkgwz", BuildConfig.APPLICATION_ID)
        assertEquals("DEBUG", AppCheckProviderInstaller.PROVIDER_KIND)

        val expectedToken = "11111111-2222-3333-4444-555555555555"
        val launchIntent = Intent().putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", expectedToken)
        configureAppCheck(context, launchIntent)

        val prefs = context.getSharedPreferences(
            "com.google.firebase.appcheck.debug.store.${app.persistenceKey}",
            Context.MODE_PRIVATE
        )
        assertEquals(
            expectedToken,
            prefs.getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null)
        )

        val diag = getAppCheckDiagnostics(context)
        assertTrue(diag.initialized)
        assertEquals("DEBUG", diag.providerKind)
        assertEquals("kasa-nova-app", diag.projectId)
        assertEquals("com.aistudio.kasanova.hmkgwz", diag.applicationId)
        assertTrue(diag.hasDebugTokenOverride)
    }

    @Test
    fun firebaseConfig_authFirestoreAndFunctionsPathsPreserveProjectIdentity() = runTest {
        ensureTestFirebaseAppInitialized()
        configureAppCheck(context, null)

        val firestoreDiag = KasaFirebaseService.getFirestoreConfigDiagnostics(context)
        assertEquals("kasa-nova-app", firestoreDiag.projectId)
        assertEquals(
            "ai-studio-android-kasaaias-f502b3ec-d875-422e-b840-3deca7513d2b",
            firestoreDiag.databaseId
        )
        assertTrue(firestoreDiag.usesNamedDatabase)

        // Google Sign-In default_web_client_id generated from app/google-services.json
        val clientId = resolveDefaultWebClientId(context)
        if (hasGoogleSignInConfig(context)) {
            assertNotNull(clientId)
            assertTrue(clientId!!.contains("525873442066"))
        }

        // Cloud Functions & WhatsApp gateway fail cleanly when offline/unauthenticated
        val db = KasaDatabase.getInstance(context)
        val syncManager = FirebaseSyncManager(context, db)
        assertFalse(syncManager.isCloudSignedIn())
        val cashDropResult = syncManager.createCashDrop(10.0, "USD", "Agent", "test")
        assertTrue(cashDropResult.isFailure)

        val waStatus = FirebaseWhatsAppGateway(context).verifyIntegrationStatus()
        assertFalse(waStatus.accountConnected)
    }
}
