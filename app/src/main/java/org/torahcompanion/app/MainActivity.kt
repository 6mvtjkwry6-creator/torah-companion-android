package org.torahcompanion.app

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.*
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var offline: LinearLayout
    private lateinit var billing: BillingBridge
    private val site = "https://www.torahcompanion.org/"
    private val allowed = listOf("torahcompanion.org", "base44.app", "base44.com", "google.com", "gstatic.com")
    // The Android app never loads advertising or analytics scripts (no tracking).
    private val blocked = listOf("googletagmanager.com", "google-analytics.com", "googlesyndication.com",
        "doubleclick.net", "googleadservices.com", "connect.facebook.net", "facebook.com/tr")

    private fun internal(u: Uri) = u.host?.lowercase()?.let { h -> allowed.any { h == it || h.endsWith(".$it") } } ?: false

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = android.widget.FrameLayout(this)
        web = WebView(this); root.addView(web)
        offline = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER; visibility = View.GONE
            setBackgroundColor(0xFFF7F1E6.toInt()); setPadding(60, 60, 60, 60)
            addView(TextView(context).apply { text = "You're offline"; textSize = 22f; setTextColor(0xFF1B4191.toInt()) })
            addView(TextView(context).apply { text = "Torah Companion needs a connection to open your study. Check your internet and try again."; gravity = android.view.Gravity.CENTER })
            addView(android.widget.Button(context).apply { text = "Try again"; setOnClickListener { offline.visibility = View.GONE; web.loadUrl(site) } })
        }
        root.addView(offline)
        setContentView(root)

        billing = BillingBridge(this) { id, payload ->
            runOnUiThread { web.evaluateJavascript("window.__tcIapReply('${id.filter { it.isLetterOrDigit() }}', ${payload});", null) }
        }
        web.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false
            userAgentString = "$userAgentString TorahCompanionApp/1.0 Android"
        }
        // The page detects the app through this object and then offers Google Play billing.
        web.addJavascriptInterface(object {
            @JavascriptInterface fun post(json: String) {
                val m = JSONObject(json); val id = m.getString("id").filter { it.isLetterOrDigit() }
                when (m.getString("action")) {
                    "products" -> billing.products(id)
                    "purchase" -> billing.purchase(id, m.optString("productId"))
                    "restore", "sync" -> billing.entitlements(id)
                }
            }
        }, "tcIapAndroid")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                if (u.scheme == "http" || u.scheme == "https") { if (internal(u)) return false }
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, u)) }
                return true
            }
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val s = r.url.toString()
                return if (blocked.any { s.contains(it) }) WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0))) else null
            }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) offline.visibility = View.VISIBLE
            }
        }
        web.loadUrl(site)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (web.canGoBack()) web.goBack() else super.onBackPressed() }
}
