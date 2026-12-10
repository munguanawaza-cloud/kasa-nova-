package com.example

import android.app.Application
import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.auth.AuthScreen
import com.example.auth.AuthSessionState
import com.example.auth.UserClaims
import com.example.auth.safeAuthSessionFlow
import com.example.auth.safeAuthSessionFlowInternal
import com.example.data.firebase.KasaFirebaseService
import com.example.data.local.KasaDatabase
import com.example.ui.KasaUiState
import com.example.ui.KasaViewModel
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.KasaAuthGate
import com.example.ui.theme.KasaNovaTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class KasaP0SecurityAndMigrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        KasaDatabase.resetForTest()
    }

    @After
    fun tearDown() {
        KasaDatabase.resetForTest()
    }

    @Test
    fun p0_1_authGate_showsLoadingUntilResolved_andBlocksProtectedUi() {
        composeRule.setContent {
            KasaAuthGate(
                authSession = AuthSessionState.Loading,
                authenticatedContent = {
                    Text("Protected", modifier = Modifier.testTag("protected_dashboard_marker"))
                },
                unauthenticatedContent = {
                    AuthScreen(onAuthSuccess = {})
                }
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_loading_screen").assertExists()
        composeRule.onNodeWithTag("auth_screen_root").assertDoesNotExist()
        composeRule.onNodeWithTag("protected_dashboard_marker").assertDoesNotExist()
    }

    @Test
    fun p0_1_authGate_unauthenticatedUser_showsLoginOnly_withNoOfflineBypass() {
        composeRule.setContent {
            KasaAuthGate(
                authSession = AuthSessionState.Unauthenticated,
                authenticatedContent = {
                    Text("Protected", modifier = Modifier.testTag("protected_dashboard_marker"))
                },
                unauthenticatedContent = {
                    AuthScreen(onAuthSuccess = {})
                }
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_screen_root").assertExists()
        composeRule.onNodeWithTag("auth_mandatory_notice").assertExists()
        composeRule.onNodeWithTag("continue_offline_button").assertDoesNotExist()
        composeRule.onNodeWithTag("protected_dashboard_marker").assertDoesNotExist()
    }

    @Test
    fun p0_1_authGate_authenticatedThenSignOut_clearsViewModelStateAndReturnsToAuth() {
        var sessionState by mutableStateOf<AuthSessionState>(
            AuthSessionState.Authenticated(uid = "owner_01", email = "owner@kasanova.cd")
        )
        composeRule.setContent {
            KasaAuthGate(
                authSession = sessionState,
                authenticatedContent = { user ->
                    Text("Protected ${user.uid}", modifier = Modifier.testTag("protected_dashboard_marker"))
                },
                unauthenticatedContent = {
                    AuthScreen(onAuthSuccess = {})
                }
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("protected_dashboard_marker").assertExists()
        composeRule.onNodeWithTag("auth_screen_root").assertDoesNotExist()

        val vm = KasaViewModel(context.applicationContext as Application)
        vm.showBanner("Active session message")
        vm.onSignedOut()
        assertNull(vm.uiState.value.userClaims)
        assertFalse(vm.uiState.value.isCloudSignedIn)
        assertTrue(vm.uiState.value.chatMessages.isEmpty())
        assertTrue(vm.uiState.value.cashDrops.isEmpty())
        assertNull(vm.uiState.value.bannerMessage)

        composeRule.runOnUiThread {
            sessionState = AuthSessionState.Unauthenticated
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_screen_root").assertExists()
        composeRule.onNodeWithTag("protected_dashboard_marker").assertDoesNotExist()
    }

    @Test
    fun p0_1_sessionRestoreFailure_emitsLoadingThenUnauthenticatedSafely() = runTest {
        val failureEmissions = safeAuthSessionFlowInternal(context) {
            throw IllegalStateException("Simulated FirebaseAuth restore failure")
        }.take(2).toList()
        assertEquals(
            listOf(AuthSessionState.Loading, AuthSessionState.Unauthenticated),
            failureEmissions
        )

        val initialEmission = safeAuthSessionFlow(context).first()
        assertEquals(AuthSessionState.Loading, initialEmission)
    }

    @Test
    fun p0_2_chatScreen_hasNoManualRoleSelector_andLocksSendingWhenUnverified() {
        var uiState by mutableStateOf(
            KasaUiState(isCloudSignedIn = false, userClaims = null)
        )
        composeRule.setContent {
            KasaNovaTheme {
                ChatScreen(
                    state = uiState,
                    onSendMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_role_owner").assertDoesNotExist()
        composeRule.onNodeWithTag("chat_role_agent").assertDoesNotExist()
        composeRule.onNodeWithTag("chat_verified_role_badge").assertExists()
        composeRule.onNodeWithTag("chat_send_button").assertIsNotEnabled()

        composeRule.runOnUiThread {
            uiState = KasaUiState(
                isCloudSignedIn = true,
                userClaims = UserClaims(uid = "agent_1", email = "agent@kasanova.cd", shopId = "shop_1", role = "agent", isPendingApproval = false)
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_send_button").assertIsEnabled()
    }

    @Test
    fun p0_2_viewModel_rejectsChatSendWithoutVerifiedClaims() {
        val vm = KasaViewModel(context.applicationContext as Application)
        vm.sendChatMessage("Attempt without verified claims")
        val banner = vm.uiState.value.bannerMessage
        assertNotNull(banner)
        assertTrue(banner!!.contains("vérifiée") || banner.contains("refusé"))
    }

    @Test
    fun p0_3_firestoreConfig_usesNamedDatabaseNotDefault() {
        val dbId = KasaFirebaseService.getConfiguredDatabaseId(context)
        assertEquals("ai-studio-android-kasaaias-f502b3ec-d875-422e-b840-3deca7513d2b", dbId)
        val diag = KasaFirebaseService.getFirestoreConfigDiagnostics(context)
        assertTrue(diag.usesNamedDatabase)
        assertEquals(dbId, diag.databaseId)
    }

    @Test
    fun p0_4_migration_v6_to_v8_preservesAllTableRowsValuesAndRelationships() = runTest {
        val dbName = "migration_test_v6_v8_full.db"
        context.deleteDatabase(dbName)

        val v6Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `customers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `address` TEXT NOT NULL, `gps_lat` REAL NOT NULL, `gps_lng` REAL NOT NULL, `source` TEXT NOT NULL, `status` TEXT NOT NULL, `loyalty_points` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `cost_usd` REAL NOT NULL, `cost_cdf` REAL NOT NULL, `price_usd` REAL NOT NULL, `price_cdf` REAL NOT NULL, `stock_quantity` INTEGER NOT NULL, `video_url` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sales` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `customer_id` INTEGER NOT NULL, `product_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `product_name` TEXT NOT NULL, `customer_source` TEXT NOT NULL, `type` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `total_price` REAL NOT NULL, `profit_amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `due_date` INTEGER NOT NULL, `signature_path` TEXT NOT NULL, `is_giveaway_entry` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `amount` REAL NOT NULL, `discount_applied` REAL NOT NULL, `currency` TEXT NOT NULL, `payment_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `expenses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `expense_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `sender_role` TEXT NOT NULL, `sender_name` TEXT NOT NULL, `text` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paymentChannel` TEXT NOT NULL, `customerName` TEXT, `costOfGoods` REAL, `description` TEXT, `timestamp` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `work_shifts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date_key` TEXT NOT NULL, `user_name` TEXT NOT NULL, `role` TEXT NOT NULL, `check_in_millis` INTEGER NOT NULL, `check_out_millis` INTEGER, `zone` TEXT NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `cash_reconciliations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date_key` TEXT NOT NULL, `user_name` TEXT NOT NULL, `expected_usd` REAL NOT NULL, `actual_usd` REAL NOT NULL, `expected_cdf` REAL NOT NULL, `actual_cdf` REAL NOT NULL, `difference_usd` REAL NOT NULL, `difference_cdf` REAL NOT NULL, `status` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_locked` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        v6Helper.writableDatabase.apply {
            execSQL("INSERT INTO customers (id, name, phone, address, gps_lat, gps_lng, source, status, loyalty_points, is_synced, updated_at) VALUES (10, 'Client Dilala', '+243991000010', 'Dilala, Kolwezi', -10.71, 25.46, 'WhatsApp', 'ACTIVE', 20, 1, 1700000000000)")
            execSQL("INSERT INTO products (id, name, category, cost_usd, cost_cdf, price_usd, price_cdf, stock_quantity, video_url, is_synced, updated_at) VALUES (20, 'Mixeur Pro', 'Cuisine', 25.0, 70000.0, 45.0, 126000.0, 7, '', 1, 1700000000000)")
            execSQL("INSERT INTO sales (id, customer_id, product_id, customer_name, product_name, customer_source, type, quantity, total_price, profit_amount, currency, paid_amount, remaining_amount, due_date, signature_path, is_giveaway_entry, created_at, day_key, is_synced) VALUES (30, 10, 20, 'Client Dilala', 'Mixeur Pro', 'WhatsApp', 'INSTALLMENT', 1, 45.0, 20.0, 'USD', 20.0, 25.0, 1701000000000, '', 0, 1700000000000, '2026-12-01', 1)")
            execSQL("INSERT INTO payments (id, sale_id, customer_name, amount, discount_applied, currency, payment_date, day_key, is_synced) VALUES (40, 30, 'Client Dilala', 20.0, 0.0, 'USD', 1700000000000, '2026-12-01', 1)")
            execSQL("INSERT INTO expenses (id, title, amount, currency, expense_date, day_key, is_synced) VALUES (50, 'Transport', 5000.0, 'CDF', 1700000000000, '2026-12-01', 1)")
            execSQL("INSERT INTO chat_messages (id, remote_id, sender_role, sender_name, text, created_at, is_synced) VALUES (60, 'msg_60', 'OWNER', 'Patron', 'Stock OK', 1700000000000, 1)")
            execSQL("INSERT INTO transactions (id, type, amount, currency, paymentChannel, customerName, costOfGoods, description, timestamp, syncStatus) VALUES (70, 'SALE', 20.0, 'USD', 'CASH_USD', 'Client Dilala', 25.0, 'Acompte vente #30', 1700000000000, 'SYNCED')")
            execSQL("INSERT INTO work_shifts (id, date_key, user_name, role, check_in_millis, check_out_millis, zone, is_synced) VALUES (80, '2026-12-01', 'Agent 1', 'collector', 1700000000000, 1700007200000, 'Dilala', 1)")
            execSQL("INSERT INTO cash_reconciliations (id, date_key, user_name, expected_usd, actual_usd, expected_cdf, actual_cdf, difference_usd, difference_cdf, status, note, created_at, is_locked, is_synced) VALUES (90, '2026-12-01', 'Caissier', 20.0, 20.0, 0.0, 0.0, 0.0, 0.0, 'MATCHED', 'RAS', 1700008000000, 1, 1)")
        }
        v6Helper.close()

        val migrated = Room.databaseBuilder(context, KasaDatabase::class.java, dbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val customers = migrated.customerDao().observeAll().first()
            val products = migrated.productDao().observeAll().first()
            val sales = migrated.saleDao().observeAll().first()
            val payments = migrated.paymentDao().observeAll().first()
            val expenses = migrated.expenseDao().observeAll().first()
            val chats = migrated.chatDao().observeAll().first()
            val shifts = migrated.workShiftDao().observeAll().first()
            val recons = migrated.cashReconciliationDao().observeAll().first()

            assertEquals(1, customers.size)
            assertEquals(10L, customers.first().id)
            assertEquals(1, products.size)
            assertEquals(20L, products.first().id)
            assertEquals(1, sales.size)
            assertEquals(10L, sales.first().customerId)
            assertEquals(20L, sales.first().productId)
            assertEquals(25.0, sales.first().remainingAmount, 0.001)
            assertEquals(1, payments.size)
            assertEquals(30L, payments.first().saleId)
            assertEquals(1, expenses.size)
            assertEquals(5000.0, expenses.first().amount, 0.001)
            assertEquals(1, chats.size)
            assertEquals("Stock OK", chats.first().text)
            assertEquals(20.0, migrated.transactionDao().getCashBalanceUSD().first() ?: 0.0, 0.001)
            assertEquals(1, shifts.size)
            assertEquals("Dilala", shifts.first().zone)
            assertEquals(1, recons.size)
            assertEquals("MATCHED", recons.first().status)
            assertTrue(migrated.supplierDebtDao().observeAll().first().isEmpty())
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }
}
