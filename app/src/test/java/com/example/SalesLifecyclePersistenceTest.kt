package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.KasaOfflineRepository
import com.example.data.local.CurrencyCode
import com.example.data.local.CurrencyType
import com.example.data.local.CustomerEntity
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.ProductEntity
import com.example.data.local.SaleType
import com.example.data.local.SyncStatus
import com.example.data.local.TransactionType
import com.example.data.sync.FirebaseSyncManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Regression coverage for the existing local Room sale lifecycle. These tests use
 * a file-backed Room database (not the in-memory KasaDatabase test singleton) to
 * verify that finalized invoices and their linked ledger updates survive reopen.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SalesLifecyclePersistenceTest {
    private lateinit var context: Context
    private lateinit var database: KasaDatabase
    private lateinit var repository: KasaOfflineRepository
    private val databaseName = "sales_lifecycle_persistence_test.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        context.deleteDatabase(databaseName)
        openDatabase()
    }

    @After
    fun tearDown() {
        if (::database.isInitialized && database.isOpen) database.close()
        context.deleteDatabase(databaseName)
    }

    private fun openDatabase() {
        database = Room.databaseBuilder(context, KasaDatabase::class.java, databaseName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        repository = KasaOfflineRepository(database, FirebaseSyncManager(context, database))
    }

    private suspend fun createCustomerAndProduct(stock: Int = 6): Pair<CustomerEntity, ProductEntity> {
        val customerId = database.customerDao().insert(
            CustomerEntity(name = "Client test cycle", phone = "+243900000001", address = "Kolwezi")
        )
        val productId = database.productDao().insert(
            ProductEntity(
                name = "Produit test cycle",
                sku = "TEST-CYCLE",
                costUsd = 5.0,
                costCdf = 14000.0,
                priceUsd = 10.0,
                priceCdf = 28000.0,
                installmentPriceUsd = 12.0,
                installmentPriceCdf = 33600.0,
                stockQuantity = stock
            )
        )
        return database.customerDao().getById(customerId)!! to database.productDao().getById(productId)!!
    }

    @Test
    fun cashSalePersistsInvoiceStockMovementPaymentAndCashLedgerAcrossDatabaseReopen() = runTest {
        val (customer, product) = createCustomerAndProduct()
        val sale = repository.createSale(
            customer = customer,
            product = product,
            quantity = 2,
            saleType = SaleType.CASH,
            currency = CurrencyCode.USD,
            paidAmountInput = 0.0
        ).getOrThrow()

        assertEquals(20.0, sale.totalPrice, 0.001)
        assertEquals(0.0, sale.remainingAmount, 0.001)
        assertEquals(4, database.productDao().getById(product.id)!!.stockQuantity)
        assertEquals(1, database.paymentDao().getAllNow().count { it.saleId == sale.id })
        assertEquals(1, database.stockMovementDao().observeForProduct(product.id).first().size)
        val cashTransaction = database.transactionDao().getAllTransactions().first().single()
        assertEquals(TransactionType.SALE, cashTransaction.type)
        assertEquals(CurrencyType.USD, cashTransaction.currency)
        assertEquals(PaymentChannel.CASH_USD, cashTransaction.paymentChannel)
        assertEquals(20.0, cashTransaction.amount, 0.001)

        database.close()
        openDatabase()

        assertEquals(sale.id, database.saleDao().getById(sale.id)!!.id)
        assertEquals(4, database.productDao().getById(product.id)!!.stockQuantity)
        assertEquals(1, database.paymentDao().getAllNow().count { it.saleId == sale.id })
        assertEquals(1, database.stockMovementDao().observeForProduct(product.id).first().size)
        assertEquals(20.0, database.transactionDao().getAllTransactions().first().single().amount, 0.001)
    }

    @Test
    fun installmentSaleAndPartialCollectionPersistWithoutRecordingSaleRevenueTwice() = runTest {
        val (customer, product) = createCustomerAndProduct()
        val sale = repository.createSale(
            customer = customer,
            product = product,
            quantity = 2,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            paidAmountInput = 5.0,
            installmentCount = 2
        ).getOrThrow()

        assertEquals(24.0, sale.totalPrice, 0.001)
        assertEquals(19.0, sale.remainingAmount, 0.001)
        assertEquals(4, database.productDao().getById(product.id)!!.stockQuantity)
        assertEquals(2, database.installmentScheduleDao().getForSale(sale.id).size)

        val collection = repository.receiveInstallmentPayment(
            sale = sale,
            amount = 4.0,
            paymentChannel = PaymentChannel.CASH_USD
        ).getOrThrow()

        assertEquals(15.0, collection.updatedSale.remainingAmount, 0.001)
        assertEquals(2, database.paymentDao().getAllNow().count { it.saleId == sale.id })
        val transactions = database.transactionDao().getAllTransactions().first()
        assertEquals(2, transactions.size)
        assertEquals(1, transactions.count { it.type == TransactionType.SALE })
        assertEquals(1, transactions.count { it.type == TransactionType.COLLECTION })
        assertEquals(5.0, transactions.single { it.type == TransactionType.SALE }.amount, 0.001)
        assertTrue(transactions.single { it.type == TransactionType.COLLECTION }.amount <= 4.0)
        assertFalse(transactions.any { it.type == TransactionType.SALE && it.amount == sale.totalPrice })

        database.close()
        openDatabase()

        val reopenedSale = database.saleDao().getById(sale.id)!!
        assertEquals(15.0, reopenedSale.remainingAmount, 0.001)
        assertEquals(4, database.productDao().getById(product.id)!!.stockQuantity)
        assertEquals(2, database.paymentDao().getAllNow().count { it.saleId == sale.id })
        assertEquals(2, database.transactionDao().getAllTransactions().first().size)
    }
}
