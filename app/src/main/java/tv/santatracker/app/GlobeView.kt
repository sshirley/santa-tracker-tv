package tv.santatracker.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import tv.santatracker.core.SantaState
import java.util.Locale
import kotlin.math.abs
import android.graphics.Color as AndroidColor

/** Where the 3D view is: still loading, running, or failed (then the 2D map is shown). */
sealed interface GlobeStatus {
    data object Loading : GlobeStatus
    data object Ready : GlobeStatus
    data class Failed(val reason: String) : GlobeStatus
}

private const val GLOBE_URL = "https://appassets.androidplatform.net/assets/globe/index.html"

/** The page's background colour (#04101f): what the screen shows when the map is not drawn. */
private const val BG_R = 4
private const val BG_G = 16
private const val BG_B = 31

/**
 * The 3D fly-over: MapLibre GL JS with a globe, satellite imagery and terrain, running in a WebView.
 * The page lives in assets/globe and is served through WebViewAssetLoader.
 *
 * When the page says it is ready, the app takes a real screenshot of the WebView (PixelCopy).
 * If the map is not visible, it turns on the page's mirror mode and checks again; if it is
 * still not visible, it reports a failure so the 2D map is shown.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GlobeView(
    state: SantaState.Flying,
    zoom: Float,
    onStatus: (GlobeStatus) -> Unit,
    onDiagnostics: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val statusCallback by rememberUpdatedState(onStatus)
    val diagCallback by rememberUpdatedState(onDiagnostics)
    val main = remember { Handler(Looper.getMainLooper()) }

    val webView = remember { WebView(context) }

    remember(webView) {
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
        val consoleErrors = ArrayDeque<String>()
        var pageDiag = ""
        fun publishDiag() {
            val errors = consoleErrors.joinToString("\n")
            diagCallback(if (errors.isEmpty()) pageDiag else "$pageDiag\n$errors")
        }
        fun addError(msg: String) {
            consoleErrors.addLast(msg.take(160))
            while (consoleErrors.size > 3) consoleErrors.removeFirst()
            publishDiag()
        }

        var mirrorTried = false
        fun verifyOnScreen() {
            screenFraction(context, webView) { fraction ->
                when {
                    fraction >= 0.25f -> statusCallback(GlobeStatus.Ready)
                    !mirrorTried -> {
                        mirrorTried = true
                        addError("screen check: map not visible (${(fraction * 100).toInt()}%), trying mirror mode")
                        webView.evaluateJavascript("window.santa && santa.mirror()", null)
                        main.postDelayed({ verifyOnScreen() }, 3000)
                    }
                    else -> statusCallback(
                        GlobeStatus.Failed("the TV did not display the 3D map (${(fraction * 100).toInt()}% visible)")
                    )
                }
            }
        }

        webView.apply {
            setBackgroundColor(AndroidColor.rgb(BG_R, BG_G, BG_B))
            // The remote's D-pad stays with the app's own buttons, not the web page.
            isFocusable = false
            isFocusableInTouchMode = false
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            addJavascriptInterface(object {
                @JavascriptInterface
                fun onStatus(status: String) {
                    main.post {
                        if (status == "ready") main.postDelayed({ verifyOnScreen() }, 2000)
                        else statusCallback(GlobeStatus.Failed(status.removePrefix("error:")))
                    }
                }

                @JavascriptInterface
                fun onDiag(text: String) {
                    main.post { pageDiag = text; publishDiag() }
                }
            }, "Android")
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                        addError("console: ${message.message()} (${message.sourceId().substringAfterLast('/')}:${message.lineNumber()})")
                    }
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) addError("load error: ${error.description}")
                }
            }
            loadUrl(GLOBE_URL)
        }
        Unit
    }

    DisposableEffect(webView) {
        onDispose {
            main.removeCallbacksAndMessages(null)
            webView.stopLoading()
            webView.destroy()
        }
    }

    // Push Santa's position to the page on every tick.
    LaunchedEffect(state, zoom) {
        val next = state.next
        val prev = state.previous
        val js = String.format(
            Locale.US,
            "window.santa && santa.update(%.6f,%.6f,%.6f,%.6f,%s,%b,%s,%.6f,%.6f,%.2f)",
            state.lat, state.lng, next.lat, next.lng, jsString(next.city), state.atStop,
            jsString(prev.id), prev.lat, prev.lng, zoom,
        )
        webView.evaluateJavascript(js, null)
    }

    AndroidView(factory = { webView }, modifier = modifier)
}

/**
 * Takes a real screenshot of the middle band of [view] and reports the share of pixels that are
 * clearly not the empty page background (and not white snow).
 */
private fun screenFraction(context: Context, view: View, onResult: (Float) -> Unit) {
    val activity = context.findActivity()
    if (activity == null || view.width == 0 || view.height == 0) {
        onResult(1f) // cannot check; assume it works
        return
    }
    val loc = IntArray(2)
    view.getLocationInWindow(loc)
    val src = Rect(
        loc[0], loc[1] + (view.height * 0.30f).toInt(),
        loc[0] + view.width, loc[1] + (view.height * 0.65f).toInt(),
    )
    val bitmap = Bitmap.createBitmap(160, 60, Bitmap.Config.ARGB_8888)
    try {
        PixelCopy.request(activity.window, src, bitmap, { result ->
            if (result != PixelCopy.SUCCESS) {
                onResult(1f)
                return@request
            }
            var lit = 0
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            for (p in pixels) {
                val r = AndroidColor.red(p); val g = AndroidColor.green(p); val b = AndroidColor.blue(p)
                val diff = abs(r - BG_R) + abs(g - BG_G) + abs(b - BG_B)
                val snow = r > 200 && g > 200 && b > 200
                if (diff > 45 && !snow) lit++
            }
            onResult(lit.toFloat() / pixels.size)
        }, Handler(Looper.getMainLooper()))
    } catch (e: IllegalArgumentException) {
        onResult(1f)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun jsString(s: String): String =
    "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ") + "'"
