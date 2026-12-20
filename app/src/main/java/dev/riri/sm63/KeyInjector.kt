package dev.riri.sm63

import android.util.Log
import android.webkit.WebView

/**
 * Injects key events into the page through the __sm63Key JS shim, which
 * dispatches real DOM KeyboardEvents at the ruffle-player element.
 *
 * Why not WebView.dispatchKeyEvent: Ruffle's key listeners live on its
 * player element and only fire with DOM focus; synthetic KeyEvents from the
 * native side are unreliable through that path. The shim dispatches
 * element-targeted events, which fire regardless of focus.
 *
 * Tracks held keys so repeat-downs never double-fire and releaseAll() can
 * clean up when focus or control mode changes.
 */
class KeyInjector(private val webView: WebView) {

    private val held = mutableSetOf<Int>()

    fun inject(keyCode: Int, isDown: Boolean) {
        val wasHeld = keyCode in held
        if (isDown) {
            if (wasHeld) return
            held += keyCode
        } else {
            if (!wasHeld) return
            held -= keyCode
        }
        Log.i(TAG, "inject code=$keyCode down=$isDown held=${held.toList()}")
        webView.evaluateJavascript(
            "window.__sm63Key && window.__sm63Key($keyCode, ${if (isDown) "true" else "false"})",
            null
        )
    }

    fun isHeld(keyCode: Int): Boolean = keyCode in held

    fun releaseAll() {
        if (held.isEmpty()) return
        Log.i(TAG, "releaseAll from=${held.toList()}")
        for (code in held.toList()) {
            webView.evaluateJavascript(
                "window.__sm63Key && window.__sm63Key($code, false)",
                null
            )
        }
        held.clear()
    }

    companion object {
        private const val TAG = "SM63IN"
    }
}