package app.aeri.mobile

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.aeri.mobile.surface.NowPlayingHub
import app.aeri.mobile.ui.MixDeptRoot
import kotlinx.coroutines.flow.update

class MainActivity : ComponentActivity() {
    private var pendingDeepLink by mutableStateOf<Uri?>(null)
    private var handledLink: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After a rotation the same intent comes back, so remember which link was already opened.
        // A restored activity can also be started by a new link, which still has to open.
        handledLink = savedInstanceState?.getString(HANDLED_LINK)
        // The recent apps list also starts the app with its last link, long after that was opened.
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        pendingDeepLink = intent.data?.takeIf { !fromRecents && it.toString() != handledLink }
        setContent {
            MixDeptRoot(pendingDeepLink) {
                handledLink = pendingDeepLink?.toString()
                pendingDeepLink = null
            }
        }
    }

    override fun onStart() {
        super.onStart()
        NowPlayingHub.visibleScreens.update { it + 1 }
    }

    override fun onStop() {
        NowPlayingHub.visibleScreens.update { it - 1 }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink = intent.data
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(HANDLED_LINK, handledLink)
    }

    private companion object {
        const val HANDLED_LINK = "handled_link"
    }
}
