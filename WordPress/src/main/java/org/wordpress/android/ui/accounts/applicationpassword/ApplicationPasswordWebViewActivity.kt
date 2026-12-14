package org.wordpress.android.ui.accounts.applicationpassword

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import com.google.android.material.appbar.MaterialToolbar
import org.wordpress.android.R

/**
 * Shows a site's application password approval page in a WebView, for devices whose browser
 * doesn't support Auth Tab. The WebView hands the redirect to [ApplicationPasswordLoginActivity]
 * with an explicit intent, so no other app can receive the new password.
 */
class ApplicationPasswordWebViewActivity : AppCompatActivity() {
    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.application_password_webview_activity)

        val url = intent.getStringExtra(EXTRA_URL).orEmpty().toUri()
        val successUrl = url.getQueryParameter("success_url")?.toUri()

        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = url.host
            setNavigationOnClickListener { finish() }
        }

        webView = findViewById(R.id.web_view)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.webViewClient = RedirectCatchingClient(successUrl)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) {
            webView.loadUrl(url.toString())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    private inner class RedirectCatchingClient(private val successUrl: Uri?) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            if (successUrl != null && uri.scheme == successUrl.scheme && uri.host == successUrl.host) {
                val context = this@ApplicationPasswordWebViewActivity
                startActivity(Intent(context, ApplicationPasswordLoginActivity::class.java).setData(uri))
                finish()
                return true
            }
            // Keep web pages in the WebView. Drop other schemes (intent:, mailto: and so on) rather
            // than handing them to another app.
            return uri.scheme != "https" && uri.scheme != "http"
        }
    }

    companion object {
        private const val EXTRA_URL = "url"

        fun newIntent(context: Context, url: String): Intent =
            Intent(context, ApplicationPasswordWebViewActivity::class.java).putExtra(EXTRA_URL, url)
    }
}
