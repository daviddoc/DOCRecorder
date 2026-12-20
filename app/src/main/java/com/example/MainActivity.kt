package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.designsystem.DocFonts
import com.example.designsystem.InkDesignTheme
import com.example.domain.ThemeMode
import com.example.ui.DocRecorderMainShell
import com.example.ui.DocRecorderViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: DocRecorderViewModel = viewModel()
            val prefs by vm.preferences.collectAsStateWithLifecycle()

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
                DocRecorderMainShell(viewModel = vm)
            }
        }
    }
}
