package com.example.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.R
import com.example.core.CrashReporter
import com.example.data.local.KasaDatabase
import com.example.domain.FirebaseWhatsAppGateway
import com.example.domain.WhatsAppReminderEngine
import com.example.utils.TimeUtils
import java.util.concurrent.TimeUnit

class InstallmentReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val db = KasaDatabase.getInstance(applicationContext)
            val engine = WhatsAppReminderEngine(
                localDb = db,
                gateway = FirebaseWhatsAppGateway(applicationContext)
            )
            val summary = engine.runReminderScan(TimeUtils.nowMillis())

            if (summary.newlyCreatedCount > 0) {
                postLocalSummaryNotification(
                    context = applicationContext,
                    newlyCreated = summary.newlyCreatedCount,
                    sentApi = summary.sentViaApiCount,
                    pendingManual = summary.pendingManualCount
                )
            }

            Result.success(
                workDataOf(
                    "evaluated_schedules" to summary.evaluatedSchedules,
                    "newly_created" to summary.newlyCreatedCount,
                    "sent_api" to summary.sentViaApiCount,
                    "pending_manual" to summary.pendingManualCount,
                    "failed_api" to summary.failedApiCount,
                    "skipped_duplicate" to summary.skippedDuplicateCount
                )
            )
        } catch (e: Exception) {
            CrashReporter.logBreadcrumb("InstallmentReminderWorker", "Worker failed: ${e.message}")
            if (runAttemptCount < 3) Result.retry() else Result.failure(workDataOf("error" to (e.message ?: "scan_failed")))
        }
    }

    private fun postLocalSummaryNotification(
        context: Context,
        newlyCreated: Int,
        sentApi: Int,
        pendingManual: Int
    ) {
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Rappels d'échéances KASA NOVA",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alertes quotidiennes des tranches à échéance et relances WhatsApp"
            }
            manager.createNotificationChannel(channel)
        }

        val detail = if (sentApi > 0 && pendingManual == 0) {
            "$sentApi rappel(s) WhatsApp envoyé(s) automatiquement via l'API."
        } else {
            "$newlyCreated échéance(s) à relancer sur WhatsApp ($pendingManual en attente d'envoi manuel)."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("KASA NOVA · Échéances du jour")
            .setContentText(detail)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "kasa_installment_reminders"
        private const val NOTIFICATION_ID = 4109
    }
}

object InstallmentReminderScheduler {
    const val UNIQUE_PERIODIC_REMINDERS = "kasa_installment_reminders_periodic"
    const val UNIQUE_IMMEDIATE_REMINDERS = "kasa_installment_reminders_once"

    fun buildPeriodicRequest() = PeriodicWorkRequestBuilder<InstallmentReminderWorker>(6, TimeUnit.HOURS)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
        .build()

    fun buildImmediateRequest() = OneTimeWorkRequestBuilder<InstallmentReminderWorker>()
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
        .build()

    fun ensurePeriodicReminders(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_REMINDERS,
                ExistingPeriodicWorkPolicy.KEEP,
                buildPeriodicRequest()
            )
        }
    }

    fun runImmediateScan(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_REMINDERS,
                ExistingWorkPolicy.KEEP,
                buildImmediateRequest()
            )
        }
    }

    fun cancelAll(context: Context) {
        runCatching {
            val wm = WorkManager.getInstance(context.applicationContext)
            wm.cancelUniqueWork(UNIQUE_PERIODIC_REMINDERS)
            wm.cancelUniqueWork(UNIQUE_IMMEDIATE_REMINDERS)
        }
    }
}
