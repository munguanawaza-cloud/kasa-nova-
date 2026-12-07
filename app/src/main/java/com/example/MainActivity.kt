package com.example

import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.CrashReporter
import com.example.core.configureAppCheck
import com.example.marketing.ContactAdvertisingCenter
import com.example.ui.KasaViewModel
import com.example.ui.screens.AppNavigation
import com.example.ui.theme.KasaNovaTheme
import java.io.File

private class CrashFileHandler(
    private val crashFile: File,
    private val previousHandler: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        runCatching { crashFile.writeText(Log.getStackTraceString(throwable)) }
        if (previousHandler != null) previousHandler.uncaughtException(thread, throwable)
        else Process.killProcess(Process.myPid())
    }
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        CrashReporter.init(applicationContext)
        val crashFile = File(filesDir, "crash.txt")
        val currentHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (currentHandler !is CrashFileHandler) Thread.setDefaultUncaughtExceptionHandler(CrashFileHandler(crashFile, currentHandler))

        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        com.example.data.firebase.KasaFirebaseService.initialize(applicationContext)
        enableEdgeToEdge()

        val crashText = runCatching { if (crashFile.exists()) crashFile.readText() else null }.getOrNull()?.takeIf { it.isNotBlank() }
        if (crashText != null) {
            setContent {
                KasaNovaTheme {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(
                            Modifier.fillMaxSize().systemBarsPadding().padding(16.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(onClick = { runCatching { crashFile.delete() }; recreate() }, modifier = Modifier.testTag("clear_crash_button")) { Text("Clear & continue") }
                            SelectionContainer { Text(crashText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("crash_log_text")) }
                        }
                    }
                }
            }
            return
        }

        setContent {
            val kasaViewModel: KasaViewModel = viewModel()
            val state by kasaViewModel.uiState.collectAsStateWithLifecycle()
            var showContactCenter by remember { mutableStateOf(false) }
            KasaNovaTheme(darkTheme = state.isDarkTheme) {
                Box(Modifier.fillMaxSize()) {
                    AppNavigation(kasaViewModel)
                    if (showContactCenter) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            ContactAdvertisingCenter(state = state, onClose = { showContactCenter = false })
                        }
                    } else {
                        FloatingActionButton(
                            onClick = { showContactCenter = true },
                            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(20.dp).testTag("open_contact_advertising_center")
                        ) { Text("Ads") }
                    }
                }
            }
        }
    }
}
