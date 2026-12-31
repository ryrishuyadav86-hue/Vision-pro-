package dev.kurucan.vision

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * Web windows (YouTube, Google) drawn on virtual displays owned by this app.
 * Needs no helper app or debugging: the app only sends input to its own views.
 */
class WebShell(private val context: Context) {

    fun <T> call(block: (WebShell) -> T): T = block(this)

    private class Page(val display: VirtualDisplay) {
        var screen: Presentation? = null
        var web: WebView? = null
        var root: FrameLayout? = null
        var full: View? = null
        var fullDone: WebChromeClient.CustomViewCallback? = null
    }

    private val pages = ConcurrentHashMap<Int, Page>()
    private val main = Handler(Looper.getMainLooper())

    fun owns(displayId: Int) = pages.containsKey(displayId)

    private fun onPage(displayId: Int, block: (Page) -> Unit) {
        main.post { pages[displayId]?.let(block) }
    }

    fun destroy() {
        pages.keys.toList().forEach(::releaseDisplay)
    }

    fun createDisplay(name: String, width: Int, height: Int, dpi: Int, surface: Surface?): Int {
        val task = FutureTask {
            val display = context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
                name, width, height, dpi, surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION,
            ) ?: error("Couldn't create the window")
            val id = display.display.displayId
            pages[id] = Page(display)
            id
        }
        main.post(task)
        return task.get(5, TimeUnit.SECONDS)
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun launch(displayId: Int, component: String): String? {
        onPage(displayId) { page ->
            runCatching {
                val screen = Presentation(context, page.display.display)
                val root = FrameLayout(screen.context)
                val home = component.removePrefix(PREFIX)
                val web = WebView(screen.context)
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                web.settings.mediaPlaybackRequiresUserGesture = false
                web.webViewClient = WebViewClient()
                web.webChromeClient = object : WebChromeClient() {
                    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                        page.full = view
                        page.fullDone = callback
                        page.root?.addView(view)
                    }

                    override fun onHideCustomView() {
                        page.full?.let { page.root?.removeView(it) }
                        page.full = null
                        page.fullDone = null
                    }
                }
                root.addView(BrowserBar(screen.context, web, home).view)
                screen.setContentView(root)
                screen.show()
                page.screen = screen
                page.root = root
                page.web = web
                web.loadUrl(home)
            }
        }
        return null
    }

    /** A Presentation closes itself when its display changes size, so move the page into a new one. */
    fun resizeDisplay(displayId: Int, width: Int, height: Int, dpi: Int) {
        onPage(displayId) { page ->
            val root = page.root ?: return@onPage
            page.screen?.dismiss()
            (root.parent as? ViewGroup)?.removeView(root)
            page.display.resize(width, height, dpi)
            main.postDelayed({
                if (pages[displayId] !== page || (context as Activity).isFinishing) return@postDelayed
                runCatching {
                    (root.parent as? ViewGroup)?.removeView(root)
                    page.screen = Presentation(context, page.display.display).apply {
                        setContentView(root)
                        show()
                    }
                }
            }, 150)
        }
    }

    fun setSurface(displayId: Int, surface: Surface?) {
        onPage(displayId) {
            it.display.surface = surface
            if (surface == null) it.web?.onPause() else it.web?.onResume()
        }
    }

    fun releaseDisplay(displayId: Int) {
        main.post {
            val page = pages.remove(displayId) ?: return@post
            page.screen?.dismiss()
            page.web?.destroy()
            page.display.release()
        }
    }

    fun touch(displayId: Int, action: Int, x: Float, y: Float, downTime: Long) {
        onPage(displayId) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            it.root?.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    fun scroll(displayId: Int, x: Float, y: Float, h: Float, v: Float) {
        onPage(displayId) { it.web?.scrollBy((h * STEP).toInt(), (-v * STEP).toInt()) }
    }

    fun key(displayId: Int, action: Int, keyCode: Int, metaState: Int) {
        onPage(displayId) { page ->
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (action != KeyEvent.ACTION_UP) return@onPage
                if (page.full != null) page.fullDone?.onCustomViewHidden()
                else if (page.web?.canGoBack() == true) page.web?.goBack()
            } else {
                val now = SystemClock.uptimeMillis()
                page.root?.dispatchKeyEvent(KeyEvent(now, now, action, keyCode, 0, metaState))
            }
        }
    }

    companion object {
        const val PREFIX = "web:"
        private const val STEP = 120

        fun isWeb(component: String) = component.startsWith(PREFIX)

        fun apps() = listOf(
            entry("YouTube", "https://m.youtube.com", 0xFFE53935.toInt(), true),
            entry("Browser", "https://www.google.com", 0xFF1A73E8.toInt(), false),
        )

        private fun entry(label: String, url: String, color: Int, wide: Boolean): AppEntry {
            val back = Bitmap.createBitmap(168, 168, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            val front = Bitmap.createBitmap(168, 168, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.WHITE
                textSize = 92f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            Canvas(front).drawText(label.take(1), 84f, 116f, paint)
            return AppEntry(label, PREFIX + url, wide, back, front)
        }
    }
}
