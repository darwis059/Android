package com.duckduckgo.app.browser.speak

import android.webkit.WebView
import com.duckduckgo.di.scopes.AppScope
import dev.zacsweers.metro.ContributesBinding
import javax.inject.Inject

interface SpeakInjector {
    fun addJsInterface(webView: WebView, speakText: (String) -> Unit)
}

@ContributesBinding(AppScope::class)
class SpeakInjectorJS @Inject constructor() : SpeakInjector {
    override fun addJsInterface(webView: WebView, speakText: (String) -> Unit) {
        webView.addJavascriptInterface(SpeakJavascriptInterface(speakText), SpeakJavascriptInterface.JAVASCRIPT_INTERFACE_NAME)
    }
}
