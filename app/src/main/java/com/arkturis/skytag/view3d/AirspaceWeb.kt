package com.arkturis.skytag.view3d

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.privacy.CoarseCell
import java.io.ByteArrayInputStream

/**
 * The web view that draws the 3D scene. All its code comes from the app's assets; only map, terrain and airspace data
 * comes from the network, and only from [AirspaceBridge.ALLOWED_HOSTS]. It keeps nothing: no cookies, no page storage
 * (so the page can't save the area it showed), and the map cache is wiped when it opens and closes.
 */
@SuppressLint("SetJavaScriptEnabled")   // runs only the bundled page
class AirspaceWeb(
    context: Context,
    cell: CoarseCell,
    private val onEvent: (AirspaceBridge.Event) -> Unit,
    /** The page couldn't start or its process died. */
    private val onFailed: () -> Unit,
    private val onLink: (Uri) -> Unit,
) {
    val view = WebView(context)
    private var closed = false

    init {
        // Without this Compose measures it as wrap_content, and the page's 100% height comes out as nothing.
        view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        view.setBackgroundColor(Color.rgb(7, 12, 19))
        view.overScrollMode = WebView.OVER_SCROLL_NEVER
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            safeBrowsingEnabled = false                 // would report to Google; the page can't leave the bundled files anyway
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = AdsbClient.USER_AGENT     // the default names the phone model and Android version
            textZoom = 100
        }
        CookieManager.getInstance().setAcceptCookie(false)
        view.clearCache(true)
        view.addJavascriptInterface(Receiver(), "airspaceNative")
        view.webViewClient = Client()
        view.loadUrl(AirspaceBridge.startUrl(cell))
    }

    fun run(script: String) { if (!closed) view.evaluateJavascript(script, null) }

    fun close() {
        if (closed) return
        closed = true
        view.stopLoading()
        view.clearCache(true)
        view.destroy()
    }

    private inner class Receiver {
        /** Called by the page on a background thread. */
        @JavascriptInterface
        fun postMessage(json: String) {
            val e = AirspaceBridge.parseEvent(json) ?: return
            view.post { if (!closed) onEvent(e) }
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            if (url.scheme == "https" && url.host in AirspaceBridge.ALLOWED_HOSTS) return null   // load it normally
            val path = if (url.scheme == "https" && url.host == AirspaceBridge.APP_HOST) AirspaceBridge.assetPath(url.path) else null
            val file = path?.let { runCatching { v.context.assets.open(it) }.getOrNull() } ?: return refused()
            return WebResourceResponse(AirspaceBridge.mimeType(path), "utf-8", file)
        }

        /** Links (the map credit) open in the browser; the view itself never leaves the bundled page. */
        override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
            if (request.hasGesture() && request.url.scheme == "https" && request.url.host != AirspaceBridge.APP_HOST) onLink(request.url)
            return true
        }

        override fun onPageFinished(v: WebView, url: String) {
            // No commands means the page's code didn't run: Android System WebView is too old, or there is no WebGL.
            if (!closed) v.evaluateJavascript("typeof window.airspace") { if (!closed && it != "\"object\"") onFailed() }
        }

        /** Without this, Android closes the whole app when the web view's process runs out of memory. */
        override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (!closed) onFailed()
            return true
        }

        private fun refused() = WebResourceResponse("text/plain", "utf-8", 403, "Not allowed", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }
}
