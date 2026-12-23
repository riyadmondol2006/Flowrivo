package com.riyadm.flowrivo.system

import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient

/** Pages are drawn by a process of their own, shared by every web view. When it dies, Android ends the whole app unless each of them says it can cope. */
open class CalmWebClient(private val gone: () -> Unit = {}) : WebViewClient() {
    override fun onRenderProcessGone(v: WebView?, d: RenderProcessGoneDetail?): Boolean { gone(); return true }
}
