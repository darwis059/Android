package com.duckduckgo.app.browser.speak

import android.webkit.JavascriptInterface

class SpeakJavascriptInterface(private val speakText: (text: String) -> Unit) {

    @JavascriptInterface
    fun speak(content: String) {
        speakText(content)
    }

    companion object {
        const val JAVASCRIPT_INTERFACE_NAME = "Android"
    }
}
