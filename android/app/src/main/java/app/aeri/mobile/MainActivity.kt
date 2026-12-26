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
import app.aeri.mobile.ui.MixDeptRoot

class MainActivity : ComponentActivity() {
    private var pendingDeepLink by mutableStateOf<Uri?>(null)
    private var handledLink: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After a rotation the same intent comes back, so remember which link was already opened.
        // A restored activity can also be started by a new link, which still has to open.
        handledLink = savedInstanceState?.getString(HANDLED_LINK)
        pendingDeepLink = intent?.data?.takeIf { it.toString() != handledLink }
        setContent {
            MixDeptRoot(pendingDeepLink) {
                handledLink = pendingDeepLink?.toString()
                pendingDeepLink = null
            }
        }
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
