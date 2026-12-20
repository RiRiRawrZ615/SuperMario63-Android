package dev.riri.sm63

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Hosts the Super Mario 63 Flash game through Ruffle inside a WebView,
 * with a touch-control overlay that hides when a gamepad is connected.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var touchControls: TouchControlsView
    private lateinit var root: android.widget.FrameLayout
    private lateinit var gamepad: GamepadBridge
    private val injector by lazy { KeyInjector(webView) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        root = GameRootLayout(this, GAME_ASPECT)
        root.setBackgroundColor(Color.BLACK)

        webView = WebView(this)
        webView.setBackgroundColor(Color.BLACK)
        configureWebView(webView)
        root.addView(
            webView,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        touchControls = TouchControlsView(this) { keyCode, isDown -> injector.inject(keyCode, isDown) }
        root.addView(
            touchControls,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)

        gamepad = GamepadBridge(this) { connected ->
            // Touch controls hide while a controller is connected, come back when it leaves.
            touchControls.visibility = if (connected) View.GONE else View.VISIBLE
            // Drop any keys the touch overlay might have been holding.
            injector.releaseAll()
        }
        gamepad.attachInjector(injector)

        webView.loadUrl(GAME_URL)
        enterImmersiveMode()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(view: WebView) {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

            override fun onPageFinished(view: WebView, url: String) {
                android.util.Log.i("SM63IN", "page finished: $url")
            }

            /** The Flash stage has clickable credit links; without this guard a
             *  stray tap navigates the WebView off the game (seen 2026-12-20:
             *  page finished https://runouw.com/ right when the screen went
             *  black). Anything off the asset origin is refused. */
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url
                if (url.host != null && url.host != "appassets.androidplatform.net") {
                    android.util.Log.w("SM63IN", "nav blocked: $url")
                    return true
                }
                return false
            }

            /** Renderer death leaves a black screen with the process alive;
             * log it and rebuild the WebView instead of hanging on it. */
            override fun onRenderProcessGone(
                view: WebView,
                detail: android.webkit.RenderProcessGoneDetail
            ): Boolean {
                android.util.Log.e("SM63IN", "RENDERER GONE didCrash=${detail.didCrash()} prio=${detail.rendererPriorityAtExit()}")
                view.postDelayed({ recreate() }, 500)
                return true
            }
        }

        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            // Ruffle needs WebGL for the game's display list rendering.
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
            textZoom = 100
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Keep the wasm streaming path off disk-cache quirks.
                databasePath = null
            }
        }
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        // No long-press context menus over the game (the "right click menu"
        // RiRi kept hitting); input handling lives in the page + overlay.
        view.setLongClickable(false)

        // Console visibility: page errors land in logcat under SM63WEB.
        view.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onConsoleMessage(msg: android.webkit.ConsoleMessage): Boolean {
                android.util.Log.i("SM63WEB", "${msg.messageLevel()}: ${msg.message()} (${msg.lineNumber()})")
                return true
            }

            /** Block window.open popups (Ruffle getURL targets) outright. */
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message
            ): Boolean {
                android.util.Log.w("SM63IN", "window.open blocked")
                return false
            }
        }
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
    }

    private fun enterImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        gamepad.resume()
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
        gamepad.pause()
    }

    override fun onDestroy() {
        gamepad.shutdown()
        webView.destroy()
        super.onDestroy()
    }

    /** Gamepad keys/motion we consume ourselves (d-pad, face buttons) never reach the WebView. */
    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        return gamepad.onGenericMotionEvent(event) || super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // Gamepad d-pads arrive as key events; let the bridge see them first,
        // then fall through so the WebView (and Ruffle) get them normally.
        if (gamepad.onKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }

    companion object {
        private const val GAME_URL =
            "https://appassets.androidplatform.net/assets/index.html"

        /**
         * SM63's stage is 450x300 = 3:2, hardcoded in the game source
         * (DOMDocument.xml lines 11815-11816: _root.screensizeX/Y) and in
         * the XFL header; there is no stage-resize path in the code. Ruffle
         * stretches the stage to the canvas, so clamping the game view to
         * the stage's own aspect is what removes both the horizontal stretch
         * and the inner bars. Guessing 16:9 or 4:3 (each corrected once by
         * RiRi and then by the source) manufactured artifacts instead.
         * The touch overlay stays full-screen so controls remain in thumb
         * corners over the bars.
         */
        const val GAME_ASPECT = 450f / 300f
    }
}

/**
 * Root layout that gives one child (the game WebView) a centered box at a
 * fixed aspect and every other child (the control overlay) the full bounds.
 */
private class GameRootLayout(
    context: Context,
    private val aspect: Float
) : android.widget.FrameLayout(context) {

    private fun gameBox(w: Int, h: Int): Pair<Int, Int> {
        var gw = (h * aspect).toInt()
        var gh = h
        if (gw > w) {
            gw = w
            gh = (w / aspect).toInt()
        }
        return gw to gh
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val (gw, gh) = gameBox(w, h)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child is TouchControlsView) {
                child.measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
                )
            } else {
                child.measure(
                    MeasureSpec.makeMeasureSpec(gw, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(gh, MeasureSpec.EXACTLY)
                )
            }
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val (gw, gh) = gameBox(w, h)
        val gx = (w - gw) / 2
        val gy = (h - gh) / 2
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child is TouchControlsView) {
                child.layout(0, 0, w, h)
            } else {
                child.layout(gx, gy, gx + gw, gy + gh)
            }
        }
    }
}