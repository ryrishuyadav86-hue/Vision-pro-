package dev.kurucan.vision

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

/** Back, forward, reload, home, address bar and a pinch-friendly keyboard around a web page. */
@SuppressLint("ClickableViewAccessibility", "SetTextI18n")
class BrowserBar(private val context: Context, private val web: WebView, private val home: String) {
    private var typingAddress = false
    private var typed = ""
    private val address = text(home) {
        typingAddress = true
        typed = ""
        showAddress("Type here")
        keys.visibility = View.VISIBLE
    }
    private val keys = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
    }

    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(0xFF202124.toInt())
    }

    init {
        val bar = row()
        bar.addView(text("\u25C0") { if (web.canGoBack()) web.goBack() }, size(1f))
        bar.addView(text("\u25B6") { if (web.canGoForward()) web.goForward() }, size(1f))
        bar.addView(text("\u27F3") { web.reload() }, size(1f))
        bar.addView(text("\u2302") { web.loadUrl(home) }, size(1f))
        address.isSingleLine = true
        bar.addView(address, size(5f))
        bar.addView(text("\u2328") {
            keys.visibility = if (keys.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }, size(1f))

        for (line in listOf("1234567890", "qwertyuiop", "asdfghjkl.", "zxcvbnm-/?")) {
            val r = row()
            line.forEach { c -> r.addView(text(c.toString()) { type(c) }, size(1f)) }
            keys.addView(r)
        }
        val last = row()
        last.addView(text("Space") { type(' ') }, size(4f))
        last.addView(text("Delete") { delete() }, size(2f))
        last.addView(text("Go") { go() }, size(2f))
        keys.addView(last)

        web.webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                if (!typingAddress) address.text = url
            }
        }
        web.setOnTouchListener { _, _ ->
            typingAddress = false
            address.text = web.url ?: home
            false
        }

        view.addView(bar)
        view.addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        view.addView(keys)
    }

    private fun showAddress(empty: String) {
        address.text = typed.ifEmpty { empty }
    }

    private fun type(c: Char) {
        if (typingAddress) {
            typed += c
            showAddress("Type here")
        } else {
            KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(charArrayOf(c))
                ?.forEach { web.dispatchKeyEvent(it) }
        }
    }

    private fun delete() {
        if (typingAddress) {
            typed = typed.dropLast(1)
            showAddress("Type here")
        } else key(android.view.KeyEvent.KEYCODE_DEL)
    }

    private fun go() {
        if (typingAddress) {
            val input = typed.trim()
            if (input.isNotEmpty()) web.loadUrl(
                if ('.' in input && ' ' !in input) "https://$input"
                else "https://www.google.com/search?q=" + Uri.encode(input),
            )
            typingAddress = false
        } else key(android.view.KeyEvent.KEYCODE_ENTER)
        keys.visibility = View.GONE
    }

    private fun key(code: Int) {
        web.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        web.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
    }

    private fun row() = LinearLayout(context).apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) }

    private fun size(weight: Float) = LinearLayout.LayoutParams(0, WRAP_CONTENT, weight)

    private fun text(value: String, action: () -> Unit) = TextView(context).apply {
        text = value
        textSize = 15f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        val pad = (10 * resources.displayMetrics.density).toInt()
        setPadding(2, pad, 2, pad)
        isClickable = true
        setOnClickListener { action() }
    }
}
