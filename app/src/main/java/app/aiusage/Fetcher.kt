package app.aiusage

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.time.OffsetDateTime
import kotlin.coroutines.resume

/**
 * Reads usage the same way each site's own usage page does: a hidden browser that
 * shares the sign-in cookies from LoginActivity runs a small fetch() on the site's origin.
 * Nothing leaves the phone except the requests to claude.ai and chatgpt.com.
 */
object Fetcher {
    private const val TIMEOUT_MS = 40_000L

    fun browserUserAgent(c: Context): String =
        WebSettings.getDefaultUserAgent(c)
            .replace("; wv", "")
            .replace(Regex(" Version/\\d+(\\.\\d+)*"), "")

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(wv: WebView) {
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.userAgentString = browserUserAgent(wv.context)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(wv.settings, emptySet())
        }
    }

    fun signOut(s: Service) {
        val cm = CookieManager.getInstance()
        val host = Uri.parse(s.origin).host ?: return
        cm.getCookie(s.origin)?.split(";")?.forEach { part ->
            val name = part.substringBefore("=").trim()
            if (name.isEmpty()) return@forEach
            for (domain in listOf("", "; Domain=$host", "; Domain=.$host")) {
                cm.setCookie(s.origin, "$name=; Max-Age=0; Path=/$domain")
            }
        }
        cm.flush()
    }

    suspend fun fetch(c: Context, s: Service): ServiceUsage {
        val now = System.currentTimeMillis()
        val script = if (s == Service.CLAUDE) CLAUDE_JS else CHATGPT_JS
        // Light page first; if the site's bot check gets in the way, load the real site and retry there.
        var raw = runJs(c, "${s.origin}/robots.txt", script, waitOnBlocked = false)
        if (raw == null || raw.contains("\"blocked\":true")) {
            raw = runJs(c, "${s.origin}/", script, waitOnBlocked = true) ?: raw
        }
        if (raw == null) return ServiceUsage(true, error = "Couldn't reach ${s.title}", updatedAt = now)

        val o = runCatching { JSONObject(raw) }.getOrNull()
            ?: return ServiceUsage(true, error = "Unexpected reply from ${s.title}", updatedAt = now)
        return when {
            o.has("error") -> ServiceUsage(true, error = o.optString("error"), updatedAt = now)
            o.optBoolean("blocked") ->
                ServiceUsage(true, error = "${s.title} blocked the request (HTTP ${o.optInt("status")})", updatedAt = now)
            !o.optBoolean("auth") -> ServiceUsage(false, updatedAt = now)
            s == Service.CLAUDE -> parseClaude(o, now)
            else -> parseChatGpt(o, now)
        }
    }

    // ---------- parsing ----------

    private fun parseClaude(o: JSONObject, now: Long): ServiceUsage {
        val status = o.optInt("status", 200)
        val data = o.optJSONObject("data")
        if (status != 200 || data == null) {
            return ServiceUsage(true, error = "Claude returned HTTP $status", updatedAt = now)
        }
        val order = listOf("five_hour", "seven_day")
        val keys = data.keys().asSequence().toList()
            .sortedBy { order.indexOf(it).let { i -> if (i < 0) 99 else i } }
        val windows = keys.mapNotNull { k ->
            val w = data.optJSONObject(k) ?: return@mapNotNull null
            if (!w.has("utilization") || w.isNull("utilization")) return@mapNotNull null
            // Extra usage at 0% just means it isn't in use; don't show an empty bar for it.
            if (k == "extra_usage" && w.optDouble("utilization", 0.0) <= 0.0) return@mapNotNull null
            UsageWindow(claudeLabel(k), w.optDouble("utilization", 0.0), parseIso(w.optStringOrNull("resets_at")))
        }
        val tier = o.optStringOrNull("tier") ?: ""
        val capsArr = o.optJSONArray("caps")
        val caps = if (capsArr == null) emptyList() else (0 until capsArr.length()).map { capsArr.optString(it) }
        val plan = when {
            "max_20x" in tier -> "Max 20×"
            "max_5x" in tier -> "Max 5×"
            "claude_max" in caps -> "Max"
            "claude_pro" in caps -> "Pro"
            else -> null
        }
        return ServiceUsage(
            true, windows, plan,
            error = if (windows.isEmpty()) "No usage data yet" else null,
            updatedAt = now,
        )
    }

    // Unknown keys are internal code names; the sundial one matched "Claude Duet" on claude.ai.
    private fun claudeLabel(k: String) = when (k) {
        "five_hour" -> "5-hour"
        "seven_day" -> "Weekly"
        "seven_day_opus" -> "Weekly · Opus"
        "seven_day_sonnet" -> "Weekly · Sonnet"
        "seven_day_oauth_apps" -> "Weekly · Apps"
        "extra_usage" -> "Extra usage"
        else -> if ("sundial" in k.lowercase() || "sandial" in k.lowercase()) "Claude Duet" else k.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    private fun parseChatGpt(o: JSONObject, now: Long): ServiceUsage {
        val status = o.optInt("status", 200)
        val data = o.optJSONObject("data")
        if (status != 200 || data == null) {
            return ServiceUsage(true, error = "ChatGPT returned HTTP $status", updatedAt = now)
        }
        val rl = data.optJSONObject("rate_limit")
        val windows = listOf("primary_window", "secondary_window").mapNotNull { rl?.optJSONObject(it) }.map { w ->
            val secs = w.optLong("limit_window_seconds", 0L)
            val reset = when {
                w.has("reset_at") && !w.isNull("reset_at") -> w.optLong("reset_at") * 1000L
                w.has("reset_after_seconds") && !w.isNull("reset_after_seconds") ->
                    now + w.optLong("reset_after_seconds") * 1000L
                else -> null
            }
            UsageWindow(windowLabel(secs), w.optDouble("used_percent", 0.0), reset)
        }
        val plan = (data.optStringOrNull("plan_type") ?: o.optStringOrNull("plan"))
            ?.replaceFirstChar { it.uppercase() }
        return ServiceUsage(
            true, windows, plan,
            error = if (windows.isEmpty()) "No usage data yet" else null,
            updatedAt = now,
        )
    }

    private fun windowLabel(s: Long) = when {
        s <= 0L -> "Limit"
        s in 17_000L..19_000L -> "5-hour"
        s in 600_000L..610_000L -> "Weekly"
        s % 86_400L == 0L -> "${s / 86_400L}-day"
        else -> "${(s + 1_800L) / 3_600L}-hour"
    }

    private fun parseIso(s: String?): Long? =
        s?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }

    // ---------- hidden browser ----------

    private class Bridge(private val cb: (String) -> Unit) {
        @JavascriptInterface
        fun done(result: String) = cb(result)
    }

    private suspend fun runJs(c: Context, url: String, script: String, waitOnBlocked: Boolean): String? =
        withContext(Dispatchers.Main) {
            val main = Handler(Looper.getMainLooper())
            var last: String? = null
            val result = withTimeoutOrNull(TIMEOUT_MS) {
                suspendCancellableCoroutine<String> { cont ->
                    val wv = WebView(c.applicationContext)
                    configure(wv)
                    var destroyed = false
                    fun cleanup() {
                        if (!destroyed) {
                            destroyed = true
                            wv.stopLoading()
                            wv.destroy()
                        }
                    }
                    wv.addJavascriptInterface(Bridge { r ->
                        main.post {
                            if (!cont.isActive) return@post
                            if (waitOnBlocked && r.contains("\"blocked\":true")) {
                                last = r // a bot check is probably still running; wait for the next page load
                                return@post
                            }
                            cont.resume(r)
                            cleanup()
                        }
                    }, "Bridge")
                    wv.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, u: String?) {
                            if (!destroyed && cont.isActive) view.evaluateJavascript(script, null)
                        }
                    }
                    cont.invokeOnCancellation { main.post { cleanup() } }
                    wv.loadUrl(url)
                }
            }
            result ?: last
        }

    private val CLAUDE_JS = """
        (async () => {
          const out = o => Bridge.done(JSON.stringify(o));
          const isJson = r => (r.headers.get('content-type') || '').includes('json');
          try {
            const r = await fetch('/api/organizations', {credentials: 'include', headers: {accept: 'application/json'}});
            if (r.status === 401 || (r.status === 403 && isJson(r))) { out({auth: false}); return; }
            if (!isJson(r)) { out({blocked: true, status: r.status}); return; }
            const orgs = await r.json();
            if (!Array.isArray(orgs) || !orgs.length) { out({auth: false}); return; }
            const caps = o => o.capabilities || [];
            const org = orgs.find(o => caps(o).some(c => c === 'claude_max' || c === 'claude_pro'))
                     || orgs.find(o => caps(o).includes('chat')) || orgs[0];
            const u = await fetch('/api/organizations/' + org.uuid + '/usage', {credentials: 'include', headers: {accept: 'application/json'}});
            if (!isJson(u)) { out({blocked: true, status: u.status}); return; }
            out({auth: true, status: u.status, caps: caps(org), tier: org.rate_limit_tier || null, data: await u.json()});
          } catch (e) { out({error: String(e)}); }
        })();
    """.trimIndent()

    private val CHATGPT_JS = """
        (async () => {
          const out = o => Bridge.done(JSON.stringify(o));
          const isJson = r => (r.headers.get('content-type') || '').includes('json');
          try {
            const s = await fetch('/api/auth/session', {credentials: 'include', headers: {accept: 'application/json'}});
            if (!isJson(s)) { out({blocked: true, status: s.status}); return; }
            const sess = await s.json();
            if (!sess || !sess.accessToken) { out({auth: false}); return; }
            const h = {Authorization: 'Bearer ' + sess.accessToken, accept: 'application/json'};
            if (sess.account && sess.account.id) h['ChatGPT-Account-Id'] = sess.account.id;
            const u = await fetch('/backend-api/wham/usage', {credentials: 'include', headers: h});
            if (u.status === 401) { out({auth: false}); return; }
            if (!isJson(u)) { out({blocked: true, status: u.status}); return; }
            out({auth: true, status: u.status, plan: (sess.account && sess.account.planType) || null, data: await u.json()});
          } catch (e) { out({error: String(e)}); }
        })();
    """.trimIndent()
}
