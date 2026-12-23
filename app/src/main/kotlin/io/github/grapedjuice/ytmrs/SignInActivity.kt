package io.github.grapedjuice.ytmrs

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.os.StrictMode
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.IconButton
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalSpec
import io.github.grapedjuice.ytmrs.ui.Palette
import io.github.grapedjuice.ytmrs.ui.SystemBarIcons
import io.github.grapedjuice.ytmrs.ui.WithLook
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.YtmTheme
import io.github.grapedjuice.ytmrs.ui.tight

/**
 * Google's own sign-in page, in a WebView that exists only while this screen is open. Once
 * it lands on YouTube Music signed in, the cookies it left are handed to the app (which
 * keeps them encrypted) and everything the WebView stored is wiped: cookies, storage,
 * cache, history and form data. The app never sees the password; Google's page takes it.
 */
class SignInActivity : ComponentActivity() {
    private var web by mutableStateOf<WebView?>(null)
    private var done = false
    private var page by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val view = web
                    if (view != null && view.canGoBack()) view.goBack() else finishWith(null)
                }
            },
        )
        setContent {
            WithLook(AppModel.get(this).look) { YtmTheme(Palette.tokens(null, LocalSpec.current)) {
                SystemBarIcons(Ytm.light)
                Column(Modifier.fillMaxSize().background(Ytm.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(Icons.Close, stringResource(R.string.close), { finishWith(null) })
                        Spacer(Modifier.width(6.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.sign_in_title), color = Ytm.text, style = tight(16.sp, FontWeight.Bold), maxLines = 1)
                            Text(
                                page.substringAfter("://").substringBefore('/').ifEmpty { stringResource(R.string.sign_in_loading) },
                                color = Ytm.dim, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    web?.let { view -> AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().weight(1f)) }
                }
            } }
        }
        // The first WebView of the process loads its engine, which can take seconds: the screen
        // shows first (one frame drawn), then the WebView is made.
        android.view.Choreographer.getInstance().postFrameCallback {
            window.decorView.post { if (!isFinishing && !isDestroyed) makeWeb(savedInstanceState) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun makeWeb(savedInstanceState: Bundle?) {
        // The system WebView reads its own files as it starts; that is its business, not the app's.
        val policy = StrictMode.allowThreadDiskReads()
        val view = try {
            WebView(this)
        } finally {
            StrictMode.setThreadPolicy(policy)
        }
        val cookies = CookieManager.getInstance()
        // Start clean: no one else's session is picked up.
        cookies.removeAllCookies(null)
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(view, true)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            setSupportMultipleWindows(false)
            // The phone's own browser, as far as the page can tell: an embedded view's marks
            // ("; wv" and "Version/4.0") are left out.
            userAgentString = userAgentString.replace("; wv", "").replace(Regex("Version/\\d+(\\.\\d+)* "), "")
        }
        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String) {
                page = url
                if (url.startsWith(DONE_URL)) {
                    val cookie = cookies.getCookie(DONE_URL)
                    if (cookie != null && cookie.split(';').any { it.trim().startsWith("SAPISID=") }) finishWith(cookie)
                }
            }
        }
        if (savedInstanceState == null) view.loadUrl(START_URL) else view.restoreState(savedInstanceState)
        web = view
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web?.saveState(outState)
    }

    /** Hands [cookie] over (null: closed without signing in) and closes. */
    private fun finishWith(cookie: String?) {
        if (done) return
        done = true
        AppModel.get(this).account.completeSignIn(cookie)
        finish()
    }

    override fun onDestroy() {
        wipe()
        super.onDestroy()
    }

    /** Nothing of the sign-in stays in the WebView: cookies, storage, cache, history, form data. */
    private fun wipe() {
        val view = web ?: return
        web = null
        CookieManager.getInstance().apply {
            removeAllCookies(null)
            flush()
        }
        WebStorage.getInstance().deleteAllData()
        view.stopLoading()
        view.clearCache(true)
        view.clearHistory()
        view.clearFormData()
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        view.destroy()
    }

    private companion object {
        const val START_URL = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"
        const val DONE_URL = "https://music.youtube.com/"
    }
}
