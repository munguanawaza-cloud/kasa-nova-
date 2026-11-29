package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.auth.hasGoogleSignInConfig
import com.example.core.CrashReporter
import com.example.data.KasaOfflineRepository
import com.example.data.local.CurrencyCode
import com.example.data.local.CurrencyType
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerSource
import com.example.data.local.KasaDatabase
import com.example.data.local.KasaTransactionConverters
import com.example.data.local.PaymentChannel
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.SaleType
import com.example.data.local.SyncStatus
import com.example.data.local.TransactionType
import com.example.data.sync.FirebaseSyncManager
import com.example.scan.ProductRef
import com.example.scan.ScanLine
import com.example.scan.ScanReportScreen
import com.example.scan.ScanUi
import com.example.scan.ScanVM
import com.example.scan.Scanner
import com.example.utils.LedgerCsvExporter
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<MainActivity>()

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Kasa Nova", appName)
  }

  @Test
  fun `default_web_client_id enables google sign in safely when provisioned`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertTrue(hasGoogleSignInConfig(context))
  }

  @Test
  fun `mainActivity launches directly to dashboard and navigates all routes without crash`() {
    assertNotNull(composeRule.activity)
    composeRule.onNodeWithTag("sync_mode_indicator")
      .assertIsDisplayed()
      .assertTextContains("Local-only", substring = true)
    composeRule.onNodeWithTag("toggle_theme_button").assertIsDisplayed()
    composeRule.onNodeWithTag("toggle_language_button").assertIsDisplayed()

    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("sync_cloud_button"))
    composeRule.onNodeWithTag("sync_cloud_button").assertIsDisplayed()

    // 1. Cash Flow Ledger + CSV export dialog
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_cash_flow"))
    composeRule.onNodeWithTag("tile_cash_flow").performClick()
    composeRule.onNodeWithTag("cash_on_hand_card").assertIsDisplayed()
    composeRule.onNodeWithTag("cashflow_export_csv_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("ledger_csv_save_device_button").assertIsDisplayed()
    composeRule.onNodeWithTag("ledger_csv_share_button").assertIsDisplayed()
    composeRule.onNodeWithTag("ledger_csv_close_button").performClick()

    // 2. New Sale + Box/OutlinedButton/DropdownMenu + full-screen ScanReport Dialog
    composeRule.onNodeWithTag("top_back_button").performClick()
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_new_sale"))
    composeRule.onNodeWithTag("tile_new_sale").performClick()
    composeRule.onNodeWithTag("open_scan_report_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("scan_report_screen").assertIsDisplayed()
    composeRule.onNodeWithTag("scan_back_button").performClick()
    composeRule.onNodeWithTag("sale_customer_dropdown").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("sale_product_dropdown").assertIsDisplayed().performClick()

    // 3. Inventory management
    composeRule.onNodeWithTag("top_back_button").performClick()
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_inventory"))
    composeRule.onNodeWithTag("tile_inventory").performClick()
    composeRule.onNodeWithTag("add_product_fab").assertIsDisplayed()

    // 4. CRM
    composeRule.onNodeWithTag("top_back_button").performClick()
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_crm"))
    composeRule.onNodeWithTag("tile_crm").performClick()
    composeRule.onNodeWithTag("crm_search_input").assertIsDisplayed()

    // 5. Chat
    composeRule.onNodeWithTag("top_back_button").performClick()
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_chat"))
    composeRule.onNodeWithTag("tile_chat").performClick()
    composeRule.onNodeWithTag("chat_message_input").assertIsDisplayed()

    // 6. AI Advisor
    composeRule.onNodeWithTag("top_back_button").performClick()
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_ai"))
    composeRule.onNodeWithTag("tile_ai").performClick()
    composeRule.onNodeWithTag("ai_analyze_today_button").assertIsDisplayed()
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("ai_empty_state_card"))
    composeRule.onNodeWithTag("ai_empty_state_card").assertIsDisplayed()

    // 7. Lead Finder & Analytics
    composeRule.onNodeWithTag("top_back_button").performClick()
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_lead_finder"))
    composeRule.onNodeWithTag("tile_lead_finder").performClick()
    composeRule.onNodeWithTag("lead_tab_analytics").performClick()
    composeRule.onNodeWithTag("leads_analytics_dashboard").assertIsDisplayed()

    // 8. Auth Screen UI + Continue Offline
    composeRule.onNodeWithTag("top_back_button").performClick()
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_auth"))
    composeRule.onNodeWithTag("tile_auth").performClick()
    composeRule.onNodeWithTag("auth_screen_root").assertIsDisplayed()
    composeRule.onNodeWithTag("auth_pillars_card").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("google_sign_in_button").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("continue_offline_button").performScrollTo().performClick()
    composeRule.onNodeWithTag("sync_mode_indicator").assertIsDisplayed()

    // 8b. Scan Paper Report screen UI
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_scan_report"))
    composeRule.onNodeWithTag("tile_scan_report").performClick()
    composeRule.onNodeWithTag("scan_report_screen").assertIsDisplayed()
    composeRule.onNodeWithTag("scan_camera_button").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("scan_gallery_button").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("top_back_button").performClick()

    // 9. Switch to Arabic RTL and verify local-only pill label
    composeRule.onNodeWithTag("toggle_language_button").performClick()
    composeRule.onNodeWithTag("sync_mode_indicator")
      .assertIsDisplayed()
      .assertTextContains("محلي فقط", substring = true)
  }

  @Test
  fun `existing room records are preserved and financial protections remain enforced`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = KasaDatabase.getInstance(context)
    val repo = KasaOfflineRepository(db, FirebaseSyncManager(context, db))

    val custId = repo.saveCustomer(
      CustomerEntity(
        name = "Test Client Kolwezi",
        phone = "+243990000111",
        address = "Manika",
        gpsLat = -10.72,
        gpsLng = 25.49,
        source = CustomerSource.WHATSAPP
      )
    )
    val prodId = repo.saveProduct(
      ProductEntity(
        name = "Mixeur Test",
        category = ProductCategory.CUISINE,
        costUsd = 40.0,
        costCdf = 110000.0,
        priceUsd = 30.0, // deliberately below cost to test financial guard
        priceCdf = 90000.0,
        stockQuantity = 5
      )
    )

    val customer = db.customerDao().getById(custId)!!
    val product = db.productDao().getById(prodId)!!
    val blockedSale = repo.createSale(
      customer = customer,
      product = product,
      quantity = 1,
      saleType = SaleType.CASH,
      currency = CurrencyCode.USD,
      paidAmountInput = 30.0
    )
    assertTrue(blockedSale.isFailure)
    assertTrue(db.customerDao().observeAll().first().any { it.id == custId })
  }

  @Test
  fun `room enum converters fall back safely without throwing on legacy values`() {
    val converters = KasaTransactionConverters()
    assertEquals(TransactionType.SALE, converters.toTransactionType("UNKNOWN_TYPE"))
    assertEquals(CurrencyType.USD, converters.toCurrencyType("UNKNOWN_CURR"))
    assertEquals(PaymentChannel.CASH_USD, converters.toPaymentChannel("UNKNOWN_CHANNEL"))
    assertEquals(SyncStatus.PENDING, converters.toSyncStatus("UNKNOWN_SYNC"))
  }

  @Test
  fun `dual currency transactionDao keeps usd and cdf ledgers strictly separated`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appDb = com.example.data.local.AppDatabase.getDatabase(context)
    val dao = appDb.transactionDao()

    dao.insertTransaction(
      com.example.data.local.TransactionEntity(
        type = TransactionType.SALE,
        amount = 100.0,
        currency = CurrencyType.USD,
        paymentChannel = PaymentChannel.CASH_USD,
        customerName = "Client USD"
      )
    )
    dao.insertTransaction(
      com.example.data.local.TransactionEntity(
        type = TransactionType.EXPENSE,
        amount = 25.0,
        currency = CurrencyType.USD,
        paymentChannel = PaymentChannel.CASH_USD,
        description = "Transport"
      )
    )
    dao.insertTransaction(
      com.example.data.local.TransactionEntity(
        type = TransactionType.COLLECTION,
        amount = 50000.0,
        currency = CurrencyType.CDF,
        paymentChannel = PaymentChannel.MOBILE_MONEY,
        customerName = "Client CDF"
      )
    )

    assertEquals(75.0, dao.getCashBalanceUSD().first() ?: 0.0, 0.01)
    assertEquals(50000.0, dao.getCashBalanceCDF().first() ?: 0.0, 0.01)
    assertEquals(50000.0, dao.getTotalCollectionsCDF().first() ?: 0.0, 0.01)
  }

  @Test
  fun `crashReporter initializes and handles non fatal errors safely without crashing`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CrashReporter.init(context)
    CrashReporter.setUserContext(uid = null, languageCode = "FR", isOnline = false)
    CrashReporter.logBreadcrumb("Test", "Smoke breadcrumb")
    CrashReporter.recordNonFatal("Test", "Non-fatal test", IllegalStateException("Expected test"))
    CrashReporter.recordNonFatal("Test", "Cancellation ignored", CancellationException("Cancelled"))
  }

  @Test
  fun `crash txt viewer shows trace and clear button deletes crash file`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val crashFile = java.io.File(context.filesDir, "crash.txt")
    crashFile.writeText("java.lang.IllegalStateException: Sample stack trace")
    try {
      ActivityScenario.launch(MainActivity::class.java).use {
        composeRule.onNodeWithTag("clear_crash_button").assertIsDisplayed()
        composeRule.onNodeWithTag("crash_log_text")
          .assertIsDisplayed()
          .assertTextContains("Sample stack trace", substring = true)
        composeRule.onNodeWithTag("clear_crash_button").performClick()
        composeRule.waitForIdle()
        assertFalse(crashFile.exists())
      }
    } finally {
      crashFile.delete()
    }
  }

  @Test
  fun `scanner normalizes arabic digits and matches catalog products accurately`() {
    assertEquals("125٫50", Scanner.digits("١٢٥٫٥٠"))
    assertEquals(125.5, Scanner.num("١٢٥٫٥")!!, 0.01)
    assertEquals("الخلاط الكهربائي", Scanner.norm("الخلاط الكهربائي!"))

    val products = listOf(
      ProductRef(1L, "Mixeur Électrique Pro 2L"),
      ProductRef(2L, "خلاط كهربائي برو"),
      ProductRef(3L, "Fer Vapeur Maison")
    )
    val items = JSONArray().apply {
      put(JSONObject().apply {
        put("name", "الخلاط الكهربائي برو")
        put("qty", "٣")
        put("price", "٤٥")
      })
    }
    val matched = Scanner.matchItems(items, products)
    assertEquals(1, matched.size)
    assertEquals(2L, matched.first().pid)
    assertEquals("3", matched.first().qty)
    assertEquals("45", matched.first().price)
  }

  @Test
  fun `fileProvider resolves images cache path for scan camera capture`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dir = File(context.cacheDir, "images").apply { mkdirs() }
    val photoFile = File(dir, "rep_test.jpg").apply { writeText("img") }
    try {
      val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
      assertNotNull(uri)
      assertTrue(uri.toString().contains("images"))
    } finally {
      photoFile.delete()
    }
  }

  @Test
  fun `ledgerCsvExporter formats hamada group dual currency accounting csv with escaping`() {
    val transactions = listOf(
      com.example.data.local.TransactionEntity(
        id = 1L,
        type = TransactionType.SALE,
        amount = 150.0,
        currency = CurrencyType.USD,
        paymentChannel = PaymentChannel.CASH_USD,
        customerName = "Dépôt \"Mwamba\", Kolwezi",
        description = "Mixeur Pro",
        timestamp = 1700000000000L,
        syncStatus = SyncStatus.PENDING
      ),
      com.example.data.local.TransactionEntity(
        id = 2L,
        type = TransactionType.EXPENSE,
        amount = 25000.0,
        currency = CurrencyType.CDF,
        paymentChannel = PaymentChannel.CASH_CDF,
        customerName = null,
        description = "Transport",
        timestamp = 1700000100000L,
        syncStatus = SyncStatus.SYNCED
      )
    )
    val csv = LedgerCsvExporter.buildLedgerCsvContent(
      transactions = transactions,
      cashBalanceUsd = 150.0,
      cashBalanceCdf = -25000.0,
      totalSalesUsd = 150.0,
      totalExpensesUsd = 0.0,
      totalSalesCdf = 0.0,
      totalExpensesCdf = 25000.0
    )
    assertTrue(csv.startsWith("\uFEFF"))
    assertTrue(csv.contains("HAMADA GROUP - KASA NOVA ACCOUNTING LEDGER REPORT"))
    assertTrue(csv.contains("USD Cash on Hand,150.00,USD"))
    assertTrue(csv.contains("CDF Total Expenses,25000,CDF"))
    assertTrue(csv.contains("\"Dépôt \"\"Mwamba\"\", Kolwezi\""))
  }

  @Test
  fun `scanVM multi-select and batch editing updates selected lines and preserves unselected`() {
    val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = ScanVM(context)
    val line1 = ScanLine(name = "Mixeur 1", qty = "2", price = "30")
    val line2 = ScanLine(name = "Fer 2", qty = "1", price = "20")
    val line3 = ScanLine(name = "Câble 3", qty = "5", price = "5")

    val reviewState = ScanUi.Review(listOf(line1, line2, line3))
    val editMethod = ScanVM::class.java.declaredMethods.first { it.name.startsWith("setUi") }
    editMethod.isAccessible = true
    editMethod.invoke(vm, reviewState)

    // Select line 1 and line 2
    vm.toggleSelect(line1.id)
    vm.toggleSelect(line2.id)
    assertEquals(setOf(line1.id, line2.id), vm.selectedIds)

    // Apply batch edit: qty = 10, price = 25
    vm.batchEdit(vm.selectedIds, newQty = "10", newPrice = "25")
    assertTrue(vm.selectedIds.isEmpty())

    val updatedLines = (vm.ui as ScanUi.Review).lines
    val u1 = updatedLines.first { it.id == line1.id }
    val u2 = updatedLines.first { it.id == line2.id }
    val u3 = updatedLines.first { it.id == line3.id }

    assertEquals("10", u1.qty)
    assertEquals("25", u1.price)
    assertEquals("10", u2.qty)
    assertEquals("25", u2.price)
    assertEquals("5", u3.qty)
    assertEquals("5", u3.price)

    // Test batch assign product
    val productRef = ProductRef(99L, "Super Mixeur Pro")
    vm.toggleSelect(line1.id)
    vm.batchAssignProduct(vm.selectedIds, productRef)
    val assignedLine = (vm.ui as ScanUi.Review).lines.first { it.id == line1.id }
    assertEquals(99L, assignedLine.pid)
    assertEquals("Super Mixeur Pro", assignedLine.pname)
    assertEquals(1.0, assignedLine.score, 0.01)

    // Test batch remove
    vm.toggleSelect(line3.id)
    vm.batchRemove(vm.selectedIds)
    assertEquals(2, (vm.ui as ScanUi.Review).lines.size)
    assertFalse((vm.ui as ScanUi.Review).lines.any { it.id == line3.id })
  }
}
