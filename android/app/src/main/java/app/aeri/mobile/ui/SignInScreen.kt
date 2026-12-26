package app.aeri.mobile.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.net.http.SslError
import android.view.ViewGroup.LayoutParams
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

private const val MUSIC_URL = "https://music.youtube.com"
private const val SIGN_IN_URL = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com%2F"
private const val SLOW_MS = 25_000L

private enum class SignInPage(val problem: String? = null) {
    LOADING,
    SHOWN,
    OFFLINE("Can't reach Google. Check your connection and try again."),
    SLOW("Google's sign-in page is taking too long. Check your connection and try again."),
    INSECURE("The connection to Google isn't secure. Check your phone's date and time, or try another network."),
    CRASHED("The sign-in page stopped working. Updating Android System WebView in the Play Store may help.")
}

internal fun hasYouTubeSession(cookies: String?): Boolean =
    cookies.orEmpty().split(';').any {
        val (name, value) = it.trim().split('=', limit = 2).let { p -> p[0] to p.getOrElse(1) { "" } }
        value.isNotEmpty() && (name == "SAPISID" || name == "__Secure-3PAPISID")
    }

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SignInScreen(
    onDismiss: () -> Unit,
    onSignedIn: (String) -> Unit
) {
    var page by remember { mutableStateOf(SignInPage.LOADING) }
    var attempt by remember { mutableIntStateOf(0) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var notYet by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    fun finishIfSignedIn(): Boolean {
        val cookies = CookieManager.getInstance().getCookie(MUSIC_URL)
        if (finished || !hasYouTubeSession(cookies)) return finished
        finished = true
        onSignedIn(cookies)
        return true
    }

    BackHandler { web?.takeIf { it.canGoBack() && page == SignInPage.SHOWN }?.goBack() ?: onDismiss() }
    LaunchedEffect(page, attempt) {
        if (page == SignInPage.LOADING) {
            delay(SLOW_MS)
            page = SignInPage.SLOW
        }
    }
    LaunchedEffect(notYet) {
        if (notYet) {
            delay(4_000)
            notYet = false
        }
    }
    Scaffold(
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                    Text("Sign in to YouTube Music", fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { notYet = !finishIfSignedIn() }) { Text("Done") }
                }
                if (notYet) {
                    Text(
                        "You're not signed in yet. Finish signing in below first.",
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            key(attempt) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            // Without a fixed size the page may measure itself as zero pixels tall.
                            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                            setBackgroundColor(Color.TRANSPARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                private var failed = false

                                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                    failed = false
                                }

                                override fun onPageCommitVisible(view: WebView, url: String?) {
                                    if (!failed) page = SignInPage.SHOWN
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    if (failed) return
                                    if (url?.startsWith(MUSIC_URL) == true) finishIfSignedIn()
                                }

                                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                    if (request.isForMainFrame) fail(SignInPage.OFFLINE)
                                }

                                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                                    handler.cancel()
                                    if (page != SignInPage.SHOWN) fail(SignInPage.INSECURE)
                                }

                                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                    fail(SignInPage.CRASHED)
                                    return true
                                }

                                private fun fail(reason: SignInPage) {
                                    failed = true
                                    page = reason
                                }
                            }
                            loadUrl(SIGN_IN_URL)
                            web = this
                        }
                    },
                    onRelease = {
                        if (web === it) web = null
                        it.destroy()
                    }
                )
            }
            if (page != SignInPage.SHOWN) {
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
                    Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                    Alignment.CenterHorizontally
                ) {
                    val problem = page.problem
                    if (problem == null) {
                        CircularProgressIndicator()
                        Text("Opening Google's sign-in page")
                    } else {
                        Text(problem, textAlign = TextAlign.Center)
                        Button(onClick = {
                            page = SignInPage.LOADING
                            attempt++
                        }) { Text("Try again") }
                    }
                }
            }
        }
    }
}
