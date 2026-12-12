package tv.santatracker.app

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import tv.santatracker.core.SantaState
import java.util.Locale

/** Where the 3D view is: still loading, running, or failed (then the 2D map is shown). */
sealed interface GlobeStatus {
    data object Loading : GlobeStatus
    data object Ready : GlobeStatus
    data class Failed(val reason: String) : GlobeStatus
}

private const val GLOBE_URL = "https://appassets.androidplatform.net/assets/globe/index.html"

/**
 * The 3D fly-over: MapLibre GL JS with a globe, satellite imagery and terrain, running in a WebView.
 * The page lives in assets/globe and is served through WebViewAssetLoader.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GlobeView(
    state: SantaState.Flying,
    zoom: Float,
    onStatus: (GlobeStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val webView = remember {
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
        val main = Handler(Looper.getMainLooper())
        WebView(context).apply {
            setBackgroundColor(AndroidColor.rgb(4, 16, 31))
            // The remote's D-pad stays with the app's own buttons, not the web page.
            isFocusable = false
            isFocusableInTouchMode = false
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = true
            addJavascriptInterface(object {
                @JavascriptInterface
                fun onStatus(status: String) {
                    main.post {
                        onStatus(
                            if (status == "ready") GlobeStatus.Ready
                            else GlobeStatus.Failed(status.removePrefix("error:"))
                        )
                    }
                }
            }, "Android")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)
            }
            loadUrl(GLOBE_URL)
        }
    }

    DisposableEffect(webView) {
        onDispose {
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

private fun jsString(s: String): String =
    "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ") + "'"
