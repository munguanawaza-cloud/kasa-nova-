package com.example.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.security.SecureRandom
import java.util.UUID

/**
 * High-reliability resilience utilities:
 * - Exponential backoff with full jitter to avoid thundering herd network contention.
 * - Operation timeouts for network & cloud sync calls.
 * - Idempotency key generators preventing duplicate sales and payments.
 */
object ResilienceUtils {

    private val secureRandom = SecureRandom()

    /**
     * Executes [block] with exponential backoff and randomized jitter on transient failures.
     */
    suspend fun <T> withExponentialBackoffAndJitter(
        maxRetries: Int = 3,
        initialDelayMs: Long = 400L,
        maxDelayMs: Long = 4000L,
        factor: Double = 2.0,
        shouldRetry: (Throwable) -> Boolean = { true },
        block: suspend (attempt: Int) -> T
    ): T {
        var currentDelay = initialDelayMs
        for (attempt in 1..maxRetries) {
            try {
                return block(attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (attempt == maxRetries || !shouldRetry(t)) {
                    throw t
                }
                // Full jitter: random sleep between 0 and currentDelay
                val jitter = if (currentDelay > 0) secureRandom.nextLong().let { kotlin.math.abs(it) % currentDelay } else 0L
                val actualDelay = (currentDelay / 2 + jitter).coerceIn(50L, maxDelayMs)
                delay(actualDelay)
                currentDelay = (currentDelay * factor).toLong().coerceAtMost(maxDelayMs)
            }
        }
        error("Exhausted retries in withExponentialBackoffAndJitter")
    }

    /**
     * Executes [block] with a strict timeout in milliseconds.
     */
    suspend fun <T> withOperationTimeout(
        timeoutMs: Long,
        block: suspend () -> T
    ): T {
        return withTimeout(timeoutMs) {
            block()
        }
    }

    /**
     * Generates a deterministic idempotency key for transactions, sales, and payments
     * to prevent duplicate billing or multi-click duplicates.
     */
    fun generateIdempotencyKey(
        entityType: String,
        customerId: Long,
        amount: Double,
        currency: String,
        timestampMillis: Long
    ): String {
        val timeBucket = timestampMillis / 60_000L // 1-minute window deduplication
        return "${entityType}_c${customerId}_${currency}_${(amount * 100).toLong()}_t${timeBucket}"
    }

    /**
     * Generates a unique transaction identifier with timestamp and random entropy.
     */
    fun generateTransactionId(prefix: String = "tx"): String {
        val ts = System.currentTimeMillis()
        val randomHex = UUID.randomUUID().toString().replace("-", "").take(8)
        return "${prefix}_${ts}_${randomHex}"
    }
}
