package com.example.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.local.TransactionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object LedgerCsvExporter {

    fun suggestedFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "hamada_group_ledger_$stamp.csv"
    }

    fun buildLedgerCsvContent(
        transactions: List<TransactionEntity>,
        cashBalanceUsd: Double,
        cashBalanceCdf: Double,
        totalSalesUsd: Double,
        totalExpensesUsd: Double,
        totalSalesCdf: Double,
        totalExpensesCdf: Double
    ): String {
        val sb = StringBuilder()
        // UTF-8 BOM for clean French/Arabic rendering in Microsoft Excel & Google Sheets
        sb.append('\uFEFF')
        sb.append("HAMADA GROUP - KASA NOVA ACCOUNTING LEDGER REPORT\r\n")
        sb.append("Exported At,").append(escapeCsv(TimeUtils.formatDateTime(TimeUtils.nowMillis()))).append("\r\n")
        sb.append("USD Cash on Hand,").append(String.format(Locale.US, "%.2f", cashBalanceUsd)).append(",USD\r\n")
        sb.append("USD Total Sales,").append(String.format(Locale.US, "%.2f", totalSalesUsd)).append(",USD\r\n")
        sb.append("USD Total Expenses,").append(String.format(Locale.US, "%.2f", totalExpensesUsd)).append(",USD\r\n")
        sb.append("CDF Cash on Hand,").append(String.format(Locale.US, "%.0f", cashBalanceCdf)).append(",CDF\r\n")
        sb.append("CDF Total Sales,").append(String.format(Locale.US, "%.0f", totalSalesCdf)).append(",CDF\r\n")
        sb.append("CDF Total Expenses,").append(String.format(Locale.US, "%.0f", totalExpensesCdf)).append(",CDF\r\n")
        sb.append("\r\n")
        sb.append("ID,Date Time,Type,Amount,Currency,Payment Channel,Customer,Description,Sync Status\r\n")
        for (tx in transactions) {
            sb.append(tx.id).append(',')
            sb.append(escapeCsv(TimeUtils.formatDateTime(tx.timestamp))).append(',')
            sb.append(escapeCsv(tx.type.name)).append(',')
            val formattedAmt = if (tx.currency.name == "USD") {
                String.format(Locale.US, "%.2f", tx.amount)
            } else {
                String.format(Locale.US, "%.0f", tx.amount)
            }
            sb.append(formattedAmt).append(',')
            sb.append(escapeCsv(tx.currency.name)).append(',')
            sb.append(escapeCsv(tx.paymentChannel.name)).append(',')
            sb.append(escapeCsv(tx.customerName.orEmpty())).append(',')
            sb.append(escapeCsv(tx.description.orEmpty())).append(',')
            sb.append(escapeCsv(tx.syncStatus.name))
            sb.append("\r\n")
        }
        return sb.toString()
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        if (!needsQuotes) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    suspend fun exportLedgerToUri(
        context: Context,
        destinationUri: Uri,
        csvContent: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                out.write(csvContent.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Unable to open destination file.")
            Unit
        }
    }

    suspend fun prepareShareLedgerCsvUri(
        context: Context,
        csvContent: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val destFile = File(exportDir, suggestedFileName())
            destFile.writeText(csvContent, Charsets.UTF_8)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
        }
    }

    fun buildShareCsvIntent(uri: Uri): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "HAMADA GROUP · KASA NOVA Accounting Ledger (CSV)")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
