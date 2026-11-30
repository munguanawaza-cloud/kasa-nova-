package com.example.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe centralized local file logger for non-critical app exceptions and diagnostics.
 * Always persists logs to app-private storage even when Firebase/Crashlytics or network is unavailable.
 */
object AppErrorLogger {
    private const val TAG = "AppErrorLogger"
    private const val LOG_DIR_NAME = "logs"
    private const val LOG_FILE_NAME = "kasa_nonfatal_errors.log"
    private const val BACKUP_FILE_NAME = "kasa_nonfatal_errors.prev.log"
    private const val DEFAULT_MAX_BYTES = 512L * 1024L // 512 KB per file (max ~1 MB total)

    private val logDirRef = AtomicReference<File?>(null)
    private val fileLock = Any()

    @Volatile
    private var maxFileBytes: Long = DEFAULT_MAX_BYTES

    private val writerExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kasa-error-logger").apply { isDaemon = true }
    }

    fun init(context: Context, maxBytes: Long = DEFAULT_MAX_BYTES) {
        val appContext = context.applicationContext ?: context
        val dir = File(appContext.filesDir, LOG_DIR_NAME)
        initWithDirectory(dir, maxBytes)
    }

    fun initWithDirectory(logDirectory: File, maxBytes: Long = DEFAULT_MAX_BYTES) {
        maxFileBytes = maxBytes.coerceAtLeast(1024L)
        runCatching {
            if (!logDirectory.exists()) {
                logDirectory.mkdirs()
            }
            logDirRef.set(logDirectory)
        }.onFailure { err ->
            safeAndroidLogWarn(TAG, "Failed to initialize log directory: ${err.message}", err)
        }
    }

    fun getLogFile(): File? {
        val dir = logDirRef.get() ?: return null
        return File(dir, LOG_FILE_NAME)
    }

    fun getBackupLogFile(): File? {
        val dir = logDirRef.get() ?: return null
        return File(dir, BACKUP_FILE_NAME)
    }

    fun logBreadcrumb(tag: String, message: String, metadata: String = "") {
        val entry = formatEntry(
            level = "INFO",
            tag = tag,
            message = message,
            metadata = metadata,
            throwable = null
        )
        enqueueWrite(entry)
    }

    fun logNonFatal(
        tag: String,
        message: String,
        throwable: Throwable? = null,
        metadata: String = ""
    ) {
        if (throwable is CancellationException) return
        safeAndroidLogWarn(tag, message, throwable)
        val entry = formatEntry(
            level = "NON_FATAL",
            tag = tag,
            message = message,
            metadata = metadata,
            throwable = throwable
        )
        enqueueWrite(entry)
    }

    fun readLogs(maxChars: Int = 32_000): String {
        flush()
        synchronized(fileLock) {
            return runCatching {
                val active = getLogFile()
                val backup = getBackupLogFile()
                val combined = buildString {
                    if (backup != null && backup.exists()) {
                        append(backup.readText(Charsets.UTF_8))
                    }
                    if (active != null && active.exists()) {
                        append(active.readText(Charsets.UTF_8))
                    }
                }
                if (combined.length <= maxChars) combined else combined.takeLast(maxChars)
            }.getOrDefault("")
        }
    }

    fun clearLogs() {
        flush()
        synchronized(fileLock) {
            runCatching {
                getLogFile()?.delete()
                getBackupLogFile()?.delete()
            }
        }
    }

    internal fun flush(timeoutMs: Long = 2_000L) {
        runCatching {
            writerExecutor.submit {}.get(timeoutMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun enqueueWrite(formattedEntry: String) {
        val dir = logDirRef.get() ?: return
        runCatching {
            writerExecutor.execute {
                writeSynchronized(dir, formattedEntry)
            }
        }.onFailure { err ->
            safeAndroidLogWarn(TAG, "Failed to enqueue log write: ${err.message}", err)
        }
    }

    private fun writeSynchronized(dir: File, formattedEntry: String) {
        synchronized(fileLock) {
            runCatching {
                if (!dir.exists()) {
                    dir.mkdirs()
                }
                val activeFile = File(dir, LOG_FILE_NAME)
                val entryBytes = formattedEntry.toByteArray(Charsets.UTF_8)
                if (activeFile.exists() && activeFile.length() + entryBytes.size > maxFileBytes) {
                    rotateLocked(dir, activeFile)
                }
                activeFile.appendText(formattedEntry, Charsets.UTF_8)
            }.onFailure { err ->
                safeAndroidLogWarn(TAG, "Failed writing non-fatal log to disk: ${err.message}", err)
            }
        }
    }

    private fun rotateLocked(dir: File, activeFile: File) {
        val backupFile = File(dir, BACKUP_FILE_NAME)
        if (backupFile.exists()) {
            backupFile.delete()
        }
        if (!activeFile.renameTo(backupFile)) {
            activeFile.writeText("", Charsets.UTF_8)
        }
    }

    private fun formatEntry(
        level: String,
        tag: String,
        message: String,
        metadata: String,
        throwable: Throwable?
    ): String {
        val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date())
        return buildString {
            append(timestamp)
            append(" [").append(level).append(']')
            append(" [").append(tag).append(']')
            if (metadata.isNotBlank()) {
                append(" (").append(metadata).append(')')
            }
            append(' ').append(message).append('\n')
            if (throwable != null) {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                append(sw.toString())
                if (!endsWith("\n")) append('\n')
            }
        }
    }

    private fun safeAndroidLogWarn(tag: String, message: String, throwable: Throwable?) {
        runCatching {
            if (throwable != null) {
                Log.w(tag, message, throwable)
            } else {
                Log.w(tag, message)
            }
        }
    }
}
