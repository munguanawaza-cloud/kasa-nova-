package com.example

import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.CrashReporter
import com.example.core.configureAppCheck
import com.example.ui.screens.AppNavigation
import com.example.ui.theme.KasaNovaTheme
import java.io.File

private class CrashFileHandler(
    private val crashFile: File,
    private val previousHandler: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        runCatching {
            crashFile.writeText(Log.getStackTraceString(throwable))
        }
        if (previousHandler != null) {
            previousHandler.uncaughtException(thread, throwable)
        } else {
            Process.killProcess(Process.myPid())
        }
    }
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        CrashReporter.init(applicationContext)
        val crashFile = File(filesDir, "crash.txt")
        val currentHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (currentHandler !is CrashFileHandler) {
            Thread.setDefaultUncaughtExceptionHandler(CrashFileHandler(crashFile, currentHandler))
        }

        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        com.example.data.firebase.KasaFirebaseService.initialize(applicationContext)
        enableEdgeToEdge()

        val crashText = runCatching {
            if (crashFile.exists()) crashFile.readText() else null
        }.getOrNull()?.takeIf { it.isNotBlank() }

        if (crashText != null) {
            setContent {
                KasaNovaTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .systemBarsPadding()
                                .padding(16.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = {
                                    runCatching { crashFile.delete() }
                                    recreate()
                                },
                                modifier = Modifier.testTag("clear_crash_button")
                            ) {
                                Text("Clear & continue")
                            }
                            SelectionContainer {
                                Text(
                                    text = crashText,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.testTag("crash_log_text")
                                )
                            }
                        }
                    }
                }
            }
            return
        }

        setContent {
            KasaNovaTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavigation()
                }
            }
        }
    }
}
