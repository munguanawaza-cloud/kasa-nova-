package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.auth.hasGoogleSignInConfig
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
  fun `missing default_web_client_id disables google sign in safely`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertFalse(hasGoogleSignInConfig(context))
  }

  @Test
  fun `mainActivity launches directly to dashboard and navigates without crash`() {
    assertNotNull(composeRule.activity)
    composeRule.onNodeWithTag("toggle_theme_button").assertIsDisplayed()
    composeRule.onNodeWithTag("toggle_language_button").assertIsDisplayed()

    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("sync_cloud_button"))
    composeRule.onNodeWithTag("sync_cloud_button").assertIsDisplayed()

    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_cash_flow"))
    composeRule.onNodeWithTag("tile_cash_flow").performClick()
    composeRule.onNodeWithTag("cash_on_hand_card").assertIsDisplayed()

    composeRule.onNodeWithTag("top_back_button").performClick()
    composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("tile_lead_finder"))
    composeRule.onNodeWithTag("tile_lead_finder").performClick()
    composeRule.onNodeWithTag("lead_tab_analytics").performClick()
    composeRule.onNodeWithTag("leads_analytics_dashboard").assertIsDisplayed()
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
}
