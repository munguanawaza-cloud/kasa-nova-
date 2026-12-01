package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.KasaOfflineRepository
import com.example.data.local.CurrencyCode
import com.example.data.local.CurrencyType
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerSource
import com.example.data.local.CustomerStatus
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.PaymentEntity
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.data.local.TransactionType
import com.example.data.sync.FirebaseSyncManager
import com.example.utils.PdfGenerator
import com.example.utils.TimeUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class KasaBillingPdfTest {

    private lateinit var context: Context
    private lateinit var localDb: KasaDatabase
    private lateinit var syncManager: FirebaseSyncManager
    private lateinit var repository: KasaOfflineRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        KasaDatabase.resetForTest()
        localDb = KasaDatabase.getInstance(context)
        syncManager = FirebaseSyncManager(context, localDb)
        repository = KasaOfflineRepository(localDb, syncManager)
    }

    @After
    fun tearDown() {
        KasaDatabase.resetForTest()
    }

    @Test
    fun testSaleInvoicePdfAndWhatsAppGeneration() {
        val customer = CustomerEntity(
            id = 1L,
            name = "Jean Dupont",
            phone = "+243992120772",
            address = "Kolwezi Manika",
            source = CustomerSource.WHATSAPP,
            status = CustomerStatus.ACTIVE
        )

        val sale = SaleEntity(
            id = 42L,
            customerId = customer.id,
            productId = 10L,
            customerName = customer.name,
            productName = "Mixeur Pro",
            quantity = 2,
            type = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            totalPrice = 64.0,
            profitAmount = 24.0,
            paidAmount = 20.0,
            remainingAmount = 44.0,
            dayKey = TimeUtils.todayKey(),
            createdAt = System.currentTimeMillis(),
            dueDate = System.currentTimeMillis() + 30L * TimeUtils.MILLIS_PER_DAY
        )

        // 1. Generate Invoice PDF
        val pdfFile = PdfGenerator.generateSaleInvoicePdfFile(context, sale, customer)
        assertNotNull(pdfFile)
        assertTrue(pdfFile.exists())
        assertTrue(pdfFile.length() > 500)
        assertTrue(pdfFile.name.contains("facture_${sale.id}"))

        // 2. Format WhatsApp Message
        val waMessage = PdfGenerator.formatInvoiceWhatsAppMessage(sale, customer)
        assertTrue(waMessage.contains("KASA NOVA"))
        assertTrue(waMessage.contains("#KN-42"))
        assertTrue(waMessage.contains("Jean Dupont"))
        assertTrue(waMessage.contains("$64.00 USD"))
        assertTrue(waMessage.contains("$20.00 USD"))
        assertTrue(waMessage.contains("$44.00 USD"))
    }

    @Test
    fun testPaymentReceiptPdfAndWhatsAppGeneration() {
        val customer = CustomerEntity(
            id = 2L,
            name = "Marie Kabamba",
            phone = "+243810123456",
            address = "Kolwezi Dilala"
        )

        val sale = SaleEntity(
            id = 55L,
            customerId = customer.id,
            productId = 12L,
            customerName = customer.name,
            productName = "Batterie Solaire",
            quantity = 1,
            type = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            totalPrice = 150.0,
            profitAmount = 50.0,
            paidAmount = 50.0,
            remainingAmount = 100.0,
            dayKey = TimeUtils.todayKey(),
            createdAt = System.currentTimeMillis()
        )

        val payment = PaymentEntity(
            id = 101L,
            saleId = sale.id,
            customerName = customer.name,
            amount = 30.0,
            discountApplied = 1.5,
            currency = CurrencyCode.USD,
            paymentDate = System.currentTimeMillis(),
            dayKey = TimeUtils.todayKey()
        )

        // 1. Generate Receipt PDF
        val receiptFile = PdfGenerator.generatePaymentReceiptPdf(
            context = context,
            payment = payment,
            sale = sale,
            customer = customer,
            balanceBefore = 100.0,
            balanceAfter = 70.0,
            paymentMethod = "M-Pesa"
        )
        assertNotNull(receiptFile)
        assertTrue(receiptFile.exists())
        assertTrue(receiptFile.length() > 500)
        assertTrue(receiptFile.name.contains("recu_${payment.id}"))

        // 2. Format WhatsApp Receipt Message
        val waMessage = PdfGenerator.formatPaymentReceiptWhatsAppMessage(
            payment = payment,
            sale = sale,
            customer = customer,
            balanceBefore = 100.0,
            balanceAfter = 70.0,
            paymentMethod = "M-Pesa"
        )
        assertTrue(waMessage.contains("Reçu N°"))
        assertTrue(waMessage.contains("#REC-101"))
        assertTrue(waMessage.contains("#KN-55"))
        assertTrue(waMessage.contains("$30.00 USD"))
        assertTrue(waMessage.contains("M-Pesa"))
        assertTrue(waMessage.contains("$100.00 USD"))
        assertTrue(waMessage.contains("$70.00 USD"))
    }

    @Test
    fun testCustomerStatementPdfAndWhatsAppGeneration() {
        val customer = CustomerEntity(
            id = 3L,
            name = "Alphonse Mwamba",
            phone = "+243990000000",
            address = "Kolwezi Golf"
        )

        val saleUsd = SaleEntity(
            id = 60L,
            customerId = customer.id,
            productId = 15L,
            customerName = customer.name,
            productName = "Friteuse sans Huile",
            quantity = 1,
            type = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            totalPrice = 80.0,
            profitAmount = 30.0,
            paidAmount = 30.0,
            remainingAmount = 50.0,
            dayKey = TimeUtils.todayKey(),
            createdAt = System.currentTimeMillis()
        )

        val saleCdf = SaleEntity(
            id = 61L,
            customerId = customer.id,
            productId = 16L,
            customerName = customer.name,
            productName = "Lot Casseroles",
            quantity = 1,
            type = SaleType.CASH,
            currency = CurrencyCode.CDF,
            totalPrice = 140000.0,
            profitAmount = 40000.0,
            paidAmount = 140000.0,
            remainingAmount = 0.0,
            dayKey = TimeUtils.todayKey(),
            createdAt = System.currentTimeMillis()
        )

        val payment = PaymentEntity(
            id = 201L,
            saleId = saleUsd.id,
            customerName = customer.name,
            amount = 30.0,
            discountApplied = 0.0,
            currency = CurrencyCode.USD,
            paymentDate = System.currentTimeMillis(),
            dayKey = TimeUtils.todayKey()
        )

        // 1. Generate Statement PDF
        val statementFile = PdfGenerator.generateCustomerStatementPdf(
            context = context,
            customer = customer,
            sales = listOf(saleUsd, saleCdf),
            payments = listOf(payment)
        )
        assertNotNull(statementFile)
        assertTrue(statementFile.exists())
        assertTrue(statementFile.length() > 500)
        assertTrue(statementFile.name.contains("releve_${customer.id}"))

        // 2. Format WhatsApp Statement
        val waStatement = PdfGenerator.formatStatementWhatsAppMessage(
            customer = customer,
            sales = listOf(saleUsd, saleCdf),
            payments = listOf(payment)
        )
        assertTrue(waStatement.contains("RELEVÉ DE COMPTE CLIENT"))
        assertTrue(waStatement.contains("Alphonse Mwamba"))
        assertTrue(waStatement.contains("$80.00 USD"))
        assertTrue(waStatement.contains("$50.00 USD"))
        assertTrue(waStatement.contains("140,000 CDF"))
    }

    @Test
    fun testAuditedCancellationLogging() = runTest {
        val result = repository.recordPaymentAuditCancellation(
            paymentId = 301L,
            reason = "Erreur de saisie caisse",
            actorName = "Superviseur"
        )
        assertTrue(result.isSuccess)

        val chatEntries = localDb.chatDao().observeAll().first()
        assertTrue(chatEntries.isNotEmpty())
        val auditEntry = chatEntries.first { it.text.contains("#REC-301") }
        assertTrue(auditEntry.text.startsWith("[AUDIT FISCAL] Annulation documentée du reçu #REC-301"))
        assertTrue(auditEntry.text.contains("Erreur de saisie caisse"))
        assertEquals("Superviseur", auditEntry.senderName)
        assertEquals("OWNER", auditEntry.senderRole)
    }

    @Test
    fun testInstallmentCollectionCreatesAtomicTransaction() = runTest {
        val custId = localDb.customerDao().insert(
            CustomerEntity(name = "David NGOY", phone = "+243888888888", address = "Kolwezi")
        )
        val customer = localDb.customerDao().getById(custId)!!

        val prodId = localDb.productDao().insert(
            ProductEntity(
                name = "Blender Kasa",
                category = ProductCategory.CUISINE,
                costUsd = 15.0,
                costCdf = 42000.0,
                priceUsd = 25.0,
                priceCdf = 70000.0,
                stockQuantity = 10
            )
        )
        val product = localDb.productDao().getById(prodId)!!

        // Create sale with partial payment
        val createResult = repository.createSale(
            customer = customer,
            product = product,
            quantity = 1,
            saleType = SaleType.INSTALLMENT,
            currency = CurrencyCode.USD,
            paidAmountInput = 10.0,
            dueDateMillis = System.currentTimeMillis() + 15L * TimeUtils.MILLIS_PER_DAY
        )
        assertTrue(createResult.isSuccess)
        val createdSale = createResult.getOrThrow()
        assertEquals(15.0, createdSale.remainingAmount, 0.001)

        // Check transaction inserted for initial paid amount
        val initialTxs = localDb.transactionDao().getAllTransactions().first()
        assertTrue(initialTxs.any { it.type == TransactionType.SALE && it.amount == 10.0 && it.currency == CurrencyType.USD })

        // Collect installment payment of $10 via Mobile Money
        val paymentResult = repository.receiveInstallmentPayment(
            sale = createdSale,
            amount = 10.0,
            paymentChannel = PaymentChannel.MOBILE_MONEY
        )
        assertTrue(paymentResult.isSuccess)
        val outcome = paymentResult.getOrThrow()
        assertNotNull(outcome.createdPayment)
        assertEquals(createdSale.id, outcome.createdPayment!!.saleId)

        // Check transactionDao received the COLLECTION entry with MOBILE_MONEY
        val allTxs = localDb.transactionDao().getAllTransactions().first()
        val collectionTx = allTxs.find { it.type == TransactionType.COLLECTION && it.paymentChannel == PaymentChannel.MOBILE_MONEY }
        assertNotNull(collectionTx)
        assertEquals(outcome.netCashPaid, collectionTx!!.amount, 0.001)
        assertEquals(CurrencyType.USD, collectionTx.currency)
    }
}
