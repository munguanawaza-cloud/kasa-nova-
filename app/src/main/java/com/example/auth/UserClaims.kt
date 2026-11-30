package com.example.auth

import android.content.Context
import com.example.core.CrashReporter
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
            val tokenResult = user.getIdToken(true).await()
            val claims = tokenResult.claims
            val shopId = claims["shopId"] as? String
            val role = claims["role"] as? String

            val isPending = shopId.isNullOrBlank() || (role != "owner" && role != "agent")
            CrashReporter.setUserContext(uid = user.uid)

            UserClaims(
                uid = user.uid,
                email = user.email ?: user.displayName ?: user.uid,
                shopId = shopId,
                role = role,
                isPendingApproval = isPending
            )
        } catch (e: Exception) {
            CrashReporter.logBreadcrumb(TAG, "Claims refresh skipped or failed: ${e.message}")
            null
        }
    }
}
