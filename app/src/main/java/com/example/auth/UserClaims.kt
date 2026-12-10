package com.example.auth

import android.content.Context
import com.example.core.CrashReporter
import com.example.core.KasaPreferences
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await

data class UserClaims(
    val uid: String = "",
    val email: String = "",
    val shopId: String? = null,
    val role: String? = null, // "owner" or "agent"
    val isPendingApproval: Boolean = false
) {
    val isOwner: Boolean get() = role == "owner"
    val isAgent: Boolean get() = role == "agent"
}

object UserClaimsManager {
    private const val TAG = "UserClaimsManager"
    private const val KEY_UID = "cached_claims_uid"
    private const val KEY_EMAIL = "cached_claims_email"
    private const val KEY_SHOP_ID = "cached_claims_shop_id"
    private const val KEY_ROLE = "cached_claims_role"
    private const val KEY_PENDING = "cached_claims_pending"

    fun saveCachedClaims(context: Context, claims: UserClaims) {
        if (claims.uid.isBlank()) return
        runCatching {
            KasaPreferences.get(context).edit()
                .putString(KEY_UID, claims.uid)
                .putString(KEY_EMAIL, claims.email)
                .putString(KEY_SHOP_ID, claims.shopId ?: "")
                .putString(KEY_ROLE, claims.role ?: "")
                .putBoolean(KEY_PENDING, claims.isPendingApproval)
                .apply()
        }
    }

    fun loadCachedClaims(context: Context, expectedUid: String): UserClaims? {
        if (expectedUid.isBlank()) return null
        return runCatching {
            val prefs = KasaPreferences.get(context)
            val cachedUid = prefs.getString(KEY_UID, null)
            if (cachedUid != expectedUid) return@runCatching null
            val shopId = prefs.getString(KEY_SHOP_ID, null)?.takeIf { it.isNotBlank() }
            val role = prefs.getString(KEY_ROLE, null)?.takeIf { it.isNotBlank() }
            val isPending = shopId.isNullOrBlank() || (role != "owner" && role != "agent")
            UserClaims(
                uid = cachedUid,
                email = prefs.getString(KEY_EMAIL, null) ?: expectedUid,
                shopId = shopId,
                role = role,
                isPendingApproval = isPending || prefs.getBoolean(KEY_PENDING, true)
            )
        }.getOrNull()
    }

    fun clearCachedClaims(context: Context) {
        runCatching {
            KasaPreferences.get(context).edit()
                .remove(KEY_UID)
                .remove(KEY_EMAIL)
                .remove(KEY_SHOP_ID)
                .remove(KEY_ROLE)
                .remove(KEY_PENDING)
                .apply()
        }
    }

    suspend fun refreshClaims(context: Context? = null): UserClaims? {
        return try {
            val hasFirebase = if (context != null) {
                if (FirebaseApp.getApps(context).isEmpty()) {
                    FirebaseApp.initializeApp(context)
                }
                FirebaseApp.getApps(context).isNotEmpty()
            } else {
                runCatching { FirebaseApp.getInstance() }.isSuccess
            }
            if (!hasFirebase) return null

            val user = FirebaseAuth.getInstance().currentUser ?: return null
            val tokenResult = runCatching { user.getIdToken(true).await() }.getOrNull()
                ?: runCatching { user.getIdToken(false).await() }.getOrNull()

            if (tokenResult != null) {
                val claims = tokenResult.claims
                val shopId = claims["shopId"] as? String
                val role = claims["role"] as? String
                val isPending = shopId.isNullOrBlank() || (role != "owner" && role != "agent")
                CrashReporter.setUserContext(uid = user.uid)

                val resolved = UserClaims(
                    uid = user.uid,
                    email = user.email ?: user.displayName ?: user.uid,
                    shopId = shopId,
                    role = role,
                    isPendingApproval = isPending
                )
                if (context != null) {
                    saveCachedClaims(context, resolved)
                }
                resolved
            } else {
                val cached = context?.let { loadCachedClaims(it, user.uid) }
                if (cached != null) {
                    CrashReporter.setUserContext(uid = user.uid)
                    cached
                } else {
                    UserClaims(
                        uid = user.uid,
                        email = user.email ?: user.displayName ?: user.uid,
                        shopId = null,
                        role = null,
                        isPendingApproval = true
                    )
                }
            }
        } catch (e: Exception) {
            CrashReporter.logBreadcrumb(TAG, "Claims refresh skipped or failed: ${e.message}")
            null
        }
    }
}
