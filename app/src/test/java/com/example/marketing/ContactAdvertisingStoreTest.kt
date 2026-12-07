package com.example.marketing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.local.KasaDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContactAdvertisingStoreTest {
    private lateinit var context: Context
    private lateinit var db: ContactAdvertisingDatabase
    private lateinit var store: ContactAdvertisingStore

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ContactAdvertisingDatabase::class.java).allowMainThreadQueries().build()
        ContactAdvertisingDatabase::class.java // Keep the production store isolated from this in-memory DB for these DAO behavior tests.
    }

    @After fun tearDown() { db.close() }

    @Test fun contactProfilePersistsExactOwnerEnteredLinksAndDoesNotInventValues() = runBlocking {
        val dao = db.marketingDao()
        val entered = ContactProfile(businessName = "Kasa shop", phone = "+243000000000", whatsapp = "+243000000000", website = "https://example.org", facebook = "")
        dao.saveContact(entered)
        val stored = dao.observeContact().first()!!
        assertEquals(entered, stored)
        assertTrue(stored.instagram.isBlank())
    }

    @Test fun reviewWorkflowOnlyExposesApprovedListingAndCountsActualInAppEvents() = runBlocking {
        val dao = db.marketingDao()
        val id = dao.addAd(MarketingAd(title = "Real listing", status = "PENDING_REVIEW"))
        assertTrue(dao.observeDiscoverableAds().first().isEmpty())
        dao.setAdStatus(id, "APPROVED")
        dao.recordImpression(id)
        dao.recordClick(id)
        val ad = dao.observeDiscoverableAds().first().single()
        assertEquals(1L, ad.impressions)
        assertEquals(1L, ad.clicks)
    }

    @Test fun rejectedListingIsNotDiscoverable() = runBlocking {
        val dao = db.marketingDao()
        val id = dao.addAd(MarketingAd(title = "Review rejected", status = "PENDING_REVIEW"))
        dao.setAdStatus(id, "REJECTED")
        assertFalse(dao.observeDiscoverableAds().first().any { it.id == id })
    }
}
