package com.dogscan.app.viewer

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.dogscan.app.ui.DogColors

/** Matches inside the reading view: which one is shown, out of how many. */
data class WebMatches(val current: Int = 0, val count: Int = 0)

/** Which match to move to; [step] grows with every press of an arrow. */
data class WebSearch(val query: String = "", val step: Int = 0, val forward: Boolean = true)

/**
 * The converted document as reflowing text. No scripts, no network, no file access: the file comes from
 * outside and is only to be read. Links do nothing.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun ReadingView(html: String, search: WebSearch, onMatches: (WebMatches) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val report by rememberUpdatedState(onMatches)
    var loaded by remember { mutableStateOf(false) }
    val night = DogColors.night
    val web = remember(html, night) {
        loaded = false
        WebView(context).apply {
            settings.javaScriptEnabled = false
            settings.blockNetworkLoads = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            // Follows the system font size.
            settings.textZoom = (resources.configuration.fontScale * 100).toInt()
            setBackgroundColor(if (night) 0xFF191919.toInt() else Color.WHITE)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onPageFinished(view: WebView, url: String) {
                    loaded = true
                }
            }
            setFindListener { active, count, done -> if (done) report(WebMatches(active, count)) }
            loadDataWithBaseURL(null, if (night) nightReadingHtml(html) else html, "text/html", "utf-8", null)
        }
    }
    LaunchedEffect(web, loaded, search.query) {
        if (search.query.isBlank()) {
            web.clearMatches()
            report(WebMatches())
        } else web.findAllAsync(search.query)
    }
    LaunchedEffect(web, search.step) { if (search.step > 0) web.findNext(search.forward) }
    // Without the clip the web view paints over the header.
    key(web) { AndroidView({ web }, modifier.fillMaxSize().clipToBounds(), onRelease = WebView::destroy) }
}
