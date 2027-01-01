package com.example

import android.app.PictureInPictureParams
import android.os.Build
import android.os.Bundle
import android.content.Intent
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.navigation.NisouAppRoot
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.Nisou4kTheme
import com.example.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: MainViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val app = application as Nisou4kApp
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MainViewModel(app, app.container) as T
            }
        }
        viewModel = ViewModelProvider(this, factory)[MainViewModel::class.java]
        handlePairingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val hasShownSplash by viewModel.hasShownSplash.collectAsStateWithLifecycle()

            Nisou4kTheme(
                language = settings.language,
                backdropStyle = settings.backdropStyle
            ) {
                Crossfade(targetState = !hasShownSplash, label = "nisou_splash_crossfade") { showSplash ->
                    if (showSplash) {
                        SplashScreen(onFinished = { viewModel.markSplashFinished() })
                    } else {
                        NisouAppRoot(
                            viewModel = viewModel,
                            onRequestPip = { tryEnterPip() }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::viewModel.isInitialized) handlePairingIntent(intent)
    }

    private fun handlePairingIntent(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("nisou4k://pair", ignoreCase = true)) {
            viewModel.openPairingFromLink(data)
            intent.data = null
        }
    }

    override fun onResume() {
        super.onResume()
        if (::viewModel.isInitialized) {
            viewModel.refreshInstallPermissionState()
        }
    }

    private fun tryEnterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            }
        }
    }
}
