package com.example.marketing

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import com.example.data.local.CurrencyType
import com.example.data.local.KasaDatabase
import com.example.data.local.PaymentChannel
import com.example.data.local.SyncStatus
import com.example.data.local.TransactionEntity
import com.example.data.local.TransactionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

@Entity(tableName = "marketing_contact_profile")
data class ContactProfile(
    @PrimaryKey val id: Int = 1,
    val businessName: String = "",
    val phone: String = "",
    val whatsapp: String = "",
    val email: String = "",
    val website: String = "",
    val facebook: String = "",
    val instagram: String = "",
    val tiktok: String = ""
)

@Entity(tableName = "marketing_advertisers")
data class Advertiser(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val contact: String = "",
    val email: String = "",
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "marketing_campaigns")
data class MarketingCampaign(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val advertiserId: Long,
    val title: String,
    val objective: String = "",
    val budget: Double,
    val currency: String,
    val status: String = "DRAFT",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "marketing_ads")
data class MarketingAd(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val advertiserId: Long? = null,
    val campaignId: Long? = null,
    val productId: Long? = null,
    val title: String,
    val description: String = "",
    val mediaUri: String = "",
    val mediaMimeType: String = "",
    val priceUsd: Double = 0.0,
    val priceCdf: Double = 0.0,
    val status: String = "DRAFT",
    val featured: Boolean = false,
    val impressions: Long = 0,
    val clicks: Long = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "marketing_subscriptions")
data class AdvertiserSubscription(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val advertiserId: Long,
    val packageName: String,
    val amount: Double,
    val currency: String,
    val startedAt: Long = System.currentTimeMillis(),
    val endsAt: Long = 0,
    val status: String = "PENDING",
    val ledgerReference: String = ""
)

@Dao
interface ContactAdvertisingDao {
    @Query("SELECT * FROM marketing_contact_profile WHERE id = 1 LIMIT 1")
    fun observeContact(): Flow<ContactProfile?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveContact(profile: ContactProfile)

    @Query("SELECT * FROM marketing_advertisers ORDER BY name COLLATE NOCASE")
    fun observeAdvertisers(): Flow<List<Advertiser>>

    @Insert
    suspend fun addAdvertiser(advertiser: Advertiser): Long

    @Query("SELECT * FROM marketing_campaigns ORDER BY createdAt DESC")
    fun observeCampaigns(): Flow<List<MarketingCampaign>>

    @Insert
    suspend fun addCampaign(campaign: MarketingCampaign): Long

    @Query("UPDATE marketing_campaigns SET status = :status WHERE id = :id")
    suspend fun setCampaignStatus(id: Long, status: String)

    @Query("SELECT * FROM marketing_ads WHERE status = 'APPROVED' ORDER BY featured DESC, createdAt DESC")
    fun observeDiscoverableAds(): Flow<List<MarketingAd>>

    @Query("SELECT * FROM marketing_ads ORDER BY createdAt DESC")
    fun observeAllAds(): Flow<List<MarketingAd>>

    @Insert
    suspend fun addAd(ad: MarketingAd): Long

    @Query("UPDATE marketing_ads SET status = :status WHERE id = :id")
    suspend fun setAdStatus(id: Long, status: String)

    @Query("UPDATE marketing_ads SET impressions = impressions + 1 WHERE id = :id AND status = 'APPROVED'")
    suspend fun recordImpression(id: Long)

    @Query("UPDATE marketing_ads SET clicks = clicks + 1 WHERE id = :id AND status = 'APPROVED'")
    suspend fun recordClick(id: Long)

    @Query("SELECT * FROM marketing_subscriptions ORDER BY startedAt DESC")
    fun observeSubscriptions(): Flow<List<AdvertiserSubscription>>

    @Insert
    suspend fun addSubscription(subscription: AdvertiserSubscription): Long

    @Query("UPDATE marketing_subscriptions SET status = :status, ledgerReference = :reference WHERE id = :id")
    suspend fun setSubscriptionPayment(id: Long, status: String, reference: String)
}

@Database(
    entities = [ContactProfile::class, Advertiser::class, MarketingCampaign::class, MarketingAd::class, AdvertiserSubscription::class],
    version = 1,
    exportSchema = false
)
abstract class ContactAdvertisingDatabase : RoomDatabase() {
    abstract fun marketingDao(): ContactAdvertisingDao

    companion object {
        @Volatile private var instance: ContactAdvertisingDatabase? = null
        fun get(context: Context): ContactAdvertisingDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                ContactAdvertisingDatabase::class.java,
                "kasa_nova_marketing.db"
            ).build().also { instance = it }
        }
    }
}

/** Business rules for commercial ad operations. Platform counters are first-party app events only. */
class ContactAdvertisingStore(context: Context) {
    private val appContext = context.applicationContext
    private val dao = ContactAdvertisingDatabase.get(appContext).marketingDao()

    val contact = dao.observeContact()
    val advertisers = dao.observeAdvertisers()
    val campaigns = dao.observeCampaigns()
    val ads = dao.observeAllAds()
    val discoverableAds = dao.observeDiscoverableAds()
    val subscriptions = dao.observeSubscriptions()

    suspend fun saveContact(profile: ContactProfile) {
        require(profile.id == 1) { "Only the single business contact profile can be saved" }
        require(profile.phone.length <= 40 && profile.whatsapp.length <= 40) { "Phone number is too long" }
        require(profile.email.length <= 254) { "Email is too long" }
        require(profile.businessName.length <= 120) { "Business name is too long" }
        listOf(profile.website, profile.facebook, profile.instagram, profile.tiktok).forEach { value ->
            require(value.isBlank() || (value.startsWith("https://") && value.length <= 500)) {
                "Social and web links must be valid HTTPS URLs"
            }
        }
        dao.saveContact(profile.copy(
            businessName = profile.businessName.trim(), phone = profile.phone.trim(),
            whatsapp = profile.whatsapp.trim(), email = profile.email.trim(),
            website = profile.website.trim(), facebook = profile.facebook.trim(),
            instagram = profile.instagram.trim(), tiktok = profile.tiktok.trim()
        ))
    }

    suspend fun addAdvertiser(name: String, contact: String, email: String): Long {
        require(name.trim().isNotEmpty()) { "Advertiser name is required" }
        require(name.trim().length <= 120 && contact.length <= 80 && email.length <= 254) { "Advertiser details are too long" }
        return dao.addAdvertiser(Advertiser(name = name.trim(), contact = contact.trim(), email = email.trim()))
    }

    suspend fun addCampaign(advertiserId: Long, title: String, objective: String, budget: Double, currency: String): Long {
        require(advertiserId > 0) { "Choose a registered advertiser" }
        require(title.trim().isNotEmpty() && title.length <= 120) { "Campaign title is required" }
        require(budget.isFinite() && budget > 0.0) { "Campaign budget must be positive" }
        require(currency == "USD" || currency == "CDF") { "Only USD and CDF are supported" }
        return dao.addCampaign(MarketingCampaign(advertiserId = advertiserId, title = title.trim(), objective = objective.trim().take(300), budget = budget, currency = currency))
    }

    suspend fun createAd(
        advertiserId: Long?, campaignId: Long?, productId: Long?, title: String,
        description: String, mediaUri: String, mediaMimeType: String,
        priceUsd: Double, priceCdf: Double, requestReview: Boolean
    ): Long {
        require(title.trim().isNotEmpty() && title.length <= 120) { "Ad title is required" }
        require(description.length <= 2000) { "Ad description is too long" }
        require(priceUsd.isFinite() && priceUsd >= 0.0 && priceCdf.isFinite() && priceCdf >= 0.0) { "Ad prices cannot be negative" }
        require(mediaUri.isBlank() || mediaUri.startsWith("content://") || mediaUri.startsWith("https://")) { "Unsupported media location" }
        return dao.addAd(MarketingAd(
            advertiserId = advertiserId, campaignId = campaignId, productId = productId,
            title = title.trim(), description = description.trim(), mediaUri = mediaUri,
            mediaMimeType = mediaMimeType, priceUsd = priceUsd, priceCdf = priceCdf,
            status = if (requestReview) "PENDING_REVIEW" else "DRAFT"
        ))
    }

    suspend fun reviewAd(adId: Long, approve: Boolean) {
        require(adId > 0) { "Invalid ad" }
        dao.setAdStatus(adId, if (approve) "APPROVED" else "REJECTED")
    }

    suspend fun setCampaignStatus(campaignId: Long, status: String) {
        require(status in setOf("DRAFT", "ACTIVE", "PAUSED", "COMPLETED")) { "Invalid campaign status" }
        dao.setCampaignStatus(campaignId, status)
    }

    suspend fun viewed(adId: Long) = dao.recordImpression(adId)
    suspend fun clicked(adId: Long) = dao.recordClick(adId)

    suspend fun createSubscription(advertiserId: Long, packageName: String, amount: Double, currency: String, endsAt: Long): Long {
        require(advertiserId > 0 && packageName.trim().isNotEmpty()) { "Choose an advertiser and package" }
        require(amount.isFinite() && amount > 0.0) { "Subscription amount must be positive" }
        require(currency == "USD" || currency == "CDF") { "Only USD and CDF are supported" }
        require(endsAt > System.currentTimeMillis()) { "Subscription end date must be in the future" }
        return dao.addSubscription(AdvertiserSubscription(advertiserId = advertiserId, packageName = packageName.trim().take(80), amount = amount, currency = currency, endsAt = endsAt))
    }

    /** Record a payment actually received in the existing Kasa ledger (not an estimate or a product sale). */
    suspend fun recordSubscriptionPayment(subscription: AdvertiserSubscription, amountReceived: Double): Result<Unit> = runCatching {
        require(subscription.id > 0 && subscription.status != "PAID") { "Subscription is invalid or already paid" }
        require(amountReceived.isFinite() && amountReceived > 0.0 && amountReceived <= subscription.amount) { "Received amount must be positive and no greater than the subscription price" }
        require(subscription.currency == "USD" || subscription.currency == "CDF") { "Only USD and CDF are supported" }
        val reference = "AD_SUBSCRIPTION_${subscription.id}"
        val ledger = KasaDatabase.getInstance(appContext).transactionDao()
        val alreadyRecorded = ledger.getAllTransactions().first().any { it.description == reference }
        require(!alreadyRecorded) { "Subscription income is already present in the Kasa ledger" }
        ledger.insertTransaction(TransactionEntity(
            type = TransactionType.COLLECTION,
            amount = amountReceived,
            currency = if (subscription.currency == "USD") CurrencyType.USD else CurrencyType.CDF,
            paymentChannel = if (subscription.currency == "USD") PaymentChannel.CASH_USD else PaymentChannel.CASH_CDF,
            description = reference,
            timestamp = System.currentTimeMillis(),
            syncStatus = SyncStatus.PENDING
        ))
        dao.setSubscriptionPayment(subscription.id, "PAID", reference)
    }
}
