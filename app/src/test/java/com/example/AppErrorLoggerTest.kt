package com.example

import com.example.core.AppErrorLogger
import com.example.core.CrashReporter
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppErrorLoggerTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("kasa_error_logger_test").toFile()
        AppErrorLogger.initWithDirectory(tempDir, maxBytes = 2048L)
        AppErrorLogger.clearLogs()
    }

    @After
    fun tearDown() {
        AppErrorLogger.clearLogs()
        tempDir.deleteRecursively()
    }

    @Test
    fun `recordNonFatal persists exception details locally when Crashlytics is unavailable`() {
        CrashReporter.setUserContext(uid = null, languageCode = "FR", isOnline = false)
        CrashReporter.logBreadcrumb("SyncManager", "Offline mode active")
        CrashReporter.recordNonFatal(
            tag = "SyncManager",
            message = "Firestore unreachable offline",
            throwable = IllegalStateException("Network unavailable")
        )

        val logContents = CrashReporter.readLocalLogs()
        assertTrue(logContents.contains("[NON_FATAL] [SyncManager]"))
        assertTrue(logContents.contains("crashlytics=unavailable"))
        assertTrue(logContents.contains("online=false"))
        assertTrue(logContents.contains("Firestore unreachable offline"))
        assertTrue(logContents.contains("IllegalStateException: Network unavailable"))
        assertTrue(logContents.contains("[INFO] [SyncManager]"))
        assertTrue(logContents.contains("Offline mode active"))
    }

    @Test
    fun `cancellationException is ignored and not logged as non fatal`() {
        CrashReporter.recordNonFatal(
            tag = "KasaViewModel",
            message = "Coroutines cancelled",
            throwable = CancellationException("Job cancelled")
        )

        val logContents = AppErrorLogger.readLogs()
        assertFalse(logContents.contains("Coroutines cancelled"))
        assertFalse(logContents.contains("Job cancelled"))
    }

    @Test
    fun `log file rotates cleanly when maxBytes threshold is exceeded`() {
        AppErrorLogger.initWithDirectory(tempDir, maxBytes = 16_384L)

        repeat(25) { idx ->
            AppErrorLogger.logNonFatal(
                tag = "RotationTest",
                message = "Entry #$idx with diagnostic payload for rotation check",
                throwable = RuntimeException("Err $idx")
            )
        }

        val combined = AppErrorLogger.readLogs(maxChars = 100_000)
        assertTrue(combined.contains("Entry #24"))
        assertFalse(combined.contains("Entry #0"))
        assertTrue(AppErrorLogger.getBackupLogFile()?.exists() == true)
        assertTrue((AppErrorLogger.getLogFile()?.length() ?: 0L) <= 16_384L)

        AppErrorLogger.clearLogs()
        assertFalse(AppErrorLogger.getLogFile()?.exists() == true)
        assertFalse(AppErrorLogger.getBackupLogFile()?.exists() == true)
    }
}
