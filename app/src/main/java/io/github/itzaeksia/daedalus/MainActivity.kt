package io.github.itzaeksia.daedalus

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import io.github.itzaeksia.daedalus.theme.DaedalusTheme
import io.github.itzaeksia.daedalus.ui.DaedalusRoot

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) follow(intent)
        setContent {
            val settings by model.settings.collectAsState()
            val palette = settings.palette(isSystemInDarkTheme())
            LaunchedEffect(palette.dark) {
                val bars = if (palette.dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            DaedalusTheme(settings, palette) { DaedalusRoot(model, settings) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    /** A PDF opened or shared from another app. */
    private fun follow(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: return
        // Other apps may only hand over content links. A file link could point at Daedalus's own private files.
        if (uri.scheme != "content") return
        if (model.shown?.unsaved == true) model.message = "Save or close the PDF you're working on first." else model.open(uri)
    }
}
