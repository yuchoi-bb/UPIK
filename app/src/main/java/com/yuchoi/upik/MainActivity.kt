package com.yuchoi.upik

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.yuchoi.upik.card.CardViewModel
import com.yuchoi.upik.data.strava.StravaRepository
import com.yuchoi.upik.editor.EditorViewModel
import com.yuchoi.upik.ui.EditorScreen
import com.yuchoi.upik.ui.theme.UpikTheme

class MainActivity : ComponentActivity() {

    private val viewModel: EditorViewModel by viewModels()
    private val cardViewModel: CardViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // Check for a new build on launch and whenever the app returns from the background.
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) viewModel.checkForUpdate()
            },
        )
        if (savedInstanceState == null) handleIncoming(intent)
        setContent {
            UpikTheme {
                EditorScreen(viewModel, cardViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    /**
     * Handles photos shared to UPIK ("공유" / "편집 앱으로 열기" from the gallery) and the
     * Strava login redirect (upik://localhost?...).
     */
    private fun handleIncoming(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.let { viewModel.openImage(it) }
            Intent.ACTION_EDIT -> intent.data?.let { viewModel.openImage(it) }
            Intent.ACTION_VIEW -> {
                val data = intent.data
                if (data != null && data.scheme == StravaRepository.REDIRECT_SCHEME) {
                    viewModel.handleStravaRedirect(data)
                }
            }
        }
    }
}
