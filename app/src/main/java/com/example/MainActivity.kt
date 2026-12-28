package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.designsystem.DocFonts
import com.example.designsystem.InkDesignTheme
import com.example.domain.ThemeMode
import com.example.ui.DocRecorderMainShell
import com.example.ui.DocRecorderViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: DocRecorderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingMediaIntent(intent)

        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()

            val darkTheme = when (prefs.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            InkDesignTheme(
                darkTheme = darkTheme,
                fontFamily = DocFonts.familyFor(prefs.fontChoice),
                shapeStyle = prefs.shapeStyle
            ) {
                DocRecorderMainShell(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.checkForUpdatesOnOpen()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingMediaIntent(intent)
    }

    private fun handleIncomingMediaIntent(incoming: Intent?) {
        incoming ?: return
        val uri: Uri? = when (incoming.action) {
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: incoming.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            }
            Intent.ACTION_VIEW -> incoming.data
            else -> null
        }
        if (uri != null) {
            incoming.action = null
            viewModel.importMediaUri(uri)
        }
    }
}
