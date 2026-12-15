package app.aiusage

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class LoginActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var service: Service
    private var finishing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        service = Service.valueOf(intent.getStringExtra(EXTRA_SERVICE) ?: Service.CLAUDE.name)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(16), dp(12))
        }
        bar.addView(TextView(this).apply {
            text = "Sign in to ${service.title}"
            setTextColor(Ui.TEXT)
            textSize = 17f
            typeface = Ui.medium
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Ui.pill(this, "Done", service.color) { done() })
        root.addView(bar)

        web = WebView(this)
        Fetcher.configure(web)
        web.settings.setSupportMultipleWindows(false)
        web.settings.javaScriptCanOpenWindowsAutomatically = true
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val scheme = req.url.scheme ?: return true
                return scheme != "http" && scheme != "https"
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (url != null && looksSignedIn(Uri.parse(url))) {
                    Handler(Looper.getMainLooper()).postDelayed({ done() }, 900)
                }
            }
        }
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(0, b.top, 0, b.bottom)
            insets
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        web.loadUrl(service.loginUrl)
    }

    /** Back on the site itself (not a login, auth or verification page) means sign-in finished. */
    private fun looksSignedIn(u: Uri): Boolean {
        val host = Uri.parse(service.origin).host ?: return false
        if (u.host != host) return false
        val path = (u.path ?: "").lowercase()
        val authWords = listOf("login", "auth", "magic", "verify", "oauth", "callback", "sso", "signup", "onboarding")
        return authWords.none { it in path }
    }

    private fun done() {
        if (finishing) return
        finishing = true
        CookieManager.getInstance().flush()
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    companion object {
        const val EXTRA_SERVICE = "service"
    }
}
