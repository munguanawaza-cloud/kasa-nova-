package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.local.CurrencyType
import com.example.data.local.CustomerEntity
import com.example.data.local.DbEncryption
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.TransactionEntity
import com.example.data.local.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class KasaDatabaseRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUpDbForTest() {
        context = ApplicationProvider.getApplicationContext()
        KasaDatabase.resetForTest()
    }

    @After
    fun tearDownDbForTest() {
        KasaDatabase.resetForTest()
    }

    @Test
    fun robolectric_uses_inMemory_room_without_sqlcipher_unsatisfiedLinkError() = runTest {
        assertTrue(DbEncryption.isRobolectric())
        assertNull(DbEncryption.getSupportFactory(context))

        val db = KasaDatabase.getInstance(context)
        val customerId = db.customerDao().insert(
            CustomerEntity(
                name = "Client Test",
                phone = "+243810000000",
                address = "Kolwezi"
            )
        )
        assertTrue(customerId > 0L)

        val customers = db.customerDao().observeAll().first()
        assertEquals(1, customers.size)
        assertEquals("Client Test", customers.first().name)
    }

    @Test
    fun unified_kasaDatabase_keeps_usd_and_cdf_transactions_separated() = runTest {
        val db = KasaDatabase.getInstance(context)
        val txDao = db.transactionDao()

        txDao.insertTransaction(
            TransactionEntity(
                type = TransactionType.SALE,
                amount = 150.0,
                currency = CurrencyType.USD,
                paymentChannel = PaymentChannel.CASH_USD,
                customerName = "Amina"
            )
        )
        txDao.insertTransaction(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amount = 25000.0,
                currency = CurrencyType.CDF,
                paymentChannel = PaymentChannel.CASH_CDF,
                description = "Transport"
            )
        )

        assertEquals(150.0, txDao.getCashBalanceUSD().first() ?: 0.0, 0.001)
        assertEquals(-25000.0, txDao.getCashBalanceCDF().first() ?: 0.0, 0.001)
    }
}
