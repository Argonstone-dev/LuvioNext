package com.argon.luvionxt.data.sources

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.argon.luvionxt.data.TrackLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

private const val TAG = "LuvioNext"

/**
 * Monochrome's Cloudflare Turnstile check, run in a real WebView.
 *
 * The page's hidden `cf-turnstile-response` field is polled for the token.
 * While Cloudflare passes the check on its own the page stays empty and
 * nothing is shown; when it wants a tap the page grows taller, [Running.needsTap]
 * turns true and [com.argon.luvionxt.ui.MonochromeCheckHost] shows the view as
 * a small card. With no screen to show it on, a check that wants a tap is given
 * up on at once, and the next track tries again later.
 */
object MonochromeCheck {

    /** Long enough to open the app and tap once the card shows. */
    private const val TIMEOUT_MS = 90_000L

    /** With no screen showing, a check that hasn't passed by now won't. */
    private const val QUIET_TIMEOUT_MS = 20_000L
    private const val POLL_MS = 400L

    /** The page is empty while the check runs quietly; anything taller is the check showing itself. */
    private const val SHOWN_HEIGHT_PX = 8

    /** The size of Cloudflare's check box, so the page lays out the same shown or not. */
    const val CARD_WIDTH_DP = 300
    const val CARD_HEIGHT_DP = 65

    class Running(val view: WebView) {
        var needsTap by mutableStateOf(false)
            internal set
    }

    private val current = MutableStateFlow<Running?>(null)
    val running: StateFlow<Running?> = current.asStateFlow()

    @Volatile
    private var screens = 0

    private val main = Handler(Looper.getMainLooper())
    private val oneAtATime = Any()

    /** Set by the card's host while the app has a screen up that can show it. */
    fun screenShowing(showing: Boolean) {
        screens = (screens + if (showing) 1 else -1).coerceAtLeast(0)
    }

    /** Blocks until the token arrives, the check fails or it runs out of time. Never on the main thread. */
    fun run(context: Context): String? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        synchronized(oneAtATime) {
            val token = CompletableFuture<String?>()
            main.post { start(context.applicationContext, token) }
            val result = runCatching { token.get(TIMEOUT_MS, TimeUnit.MILLISECONDS) }.getOrNull()
            main.post(::finish)
            TrackLog.d(TAG, "Monochrome check ${if (result != null) "passed" else "didn't pass"}")
            return result
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun start(context: Context, token: CompletableFuture<String?>) {
        val view = runCatching { WebView(context) }.getOrNull()
        if (view == null) {
            token.complete(null)
            return
        }
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        // The WebView's own name, with this app's added so the site can tell who is asking.
        view.settings.userAgentString = "${view.settings.userAgentString} ${MonochromeSession.WEBVIEW_TOKEN}"
        view.setBackgroundColor(Color.TRANSPARENT)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        // A link on the check (Cloudflare's privacy page) stays out of this little view.
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.isForMainFrame
        }
        // Laid out at the card's size before any screen shows it, so it runs with the app closed too.
        val density = context.resources.displayMetrics.density
        val width = (CARD_WIDTH_DP * density).toInt()
        val height = (CARD_HEIGHT_DP * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)

        val running = Running(view)
        current.value = running
        view.loadUrl(MonochromeSession.CHECK_URL)
        poll(running, token, SystemClock.elapsedRealtime())
    }

    private fun poll(running: Running, token: CompletableFuture<String?>, startedAt: Long) {
        if (token.isDone || current.value !== running) return
        running.view.evaluateJavascript(READ_SCRIPT) { result ->
            val reading = runCatching { JSONArray(result) }.getOrNull()
            val found = reading?.optString(0).orEmpty()
            if (found.isNotEmpty()) {
                token.complete(found)
                return@evaluateJavascript
            }
            running.needsTap = (reading?.optInt(1) ?: 0) > SHOWN_HEIGHT_PX
            val waited = SystemClock.elapsedRealtime() - startedAt
            // Nobody can tap it with the app out of sight, so give up instead of holding a WebView.
            if (screens == 0 && (running.needsTap || waited > QUIET_TIMEOUT_MS)) {
                token.complete(null)
                return@evaluateJavascript
            }
            main.postDelayed({ poll(running, token, startedAt) }, POLL_MS)
        }
    }

    /** The token field's value and how tall the page is, as [token, height]. */
    private val READ_SCRIPT: String
        get() {
            val name = JSONObject.quote(MonochromeSession.TURNSTILE_FIELD)
            return "(function(){var f=document.getElementsByName($name)[0];" +
                "return [f?f.value:'',document.body?document.body.scrollHeight:0];})()"
        }

    /** The card lets go of the view first, then it is destroyed; a WebView kept around costs tens of megabytes. */
    private fun finish() {
        val running = current.value ?: return
        current.value = null
        main.postDelayed({
            (running.view.parent as? ViewGroup)?.removeView(running.view)
            running.view.destroy()
        }, 300)
    }
}
