package app.aiusage

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class Service(
    val key: String,
    val title: String,
    val subtitle: String,
    val origin: String,
    val loginUrl: String,
    val color: Int,
) {
    CLAUDE("claude", "Claude", "Plan limits", "https://claude.ai", "https://claude.ai/login", 0xFFD97757.toInt()),
    CHATGPT("chatgpt", "ChatGPT", "Codex limits", "https://chatgpt.com", "https://chatgpt.com/auth/login", 0xFF19C37D.toInt()),
}

data class UsageWindow(val label: String, val percent: Double, val resetsAt: Long?)

data class ServiceUsage(
    val signedIn: Boolean,
    val windows: List<UsageWindow> = emptyList(),
    val plan: String? = null,
    val error: String? = null,
    val updatedAt: Long = 0L,
    val nextPayment: Long? = null,
    val costUsd: Double? = null,
) {
    fun toJson(): String = JSONObject().apply {
        put("signedIn", signedIn)
        put("plan", plan)
        put("error", error)
        put("updatedAt", updatedAt)
        put("nextPayment", nextPayment ?: -1L)
        put("costUsd", costUsd ?: -1.0)
        put("windows", JSONArray().apply {
            windows.forEach { w ->
                put(JSONObject().apply {
                    put("label", w.label)
                    put("percent", w.percent)
                    put("resetsAt", w.resetsAt ?: -1L)
                })
            }
        })
    }.toString()

    companion object {
        fun fromJson(s: String): ServiceUsage? = runCatching {
            val o = JSONObject(s)
            val arr = o.optJSONArray("windows") ?: JSONArray()
            ServiceUsage(
                signedIn = o.optBoolean("signedIn"),
                windows = (0 until arr.length()).map { i ->
                    val w = arr.getJSONObject(i)
                    UsageWindow(
                        w.getString("label"),
                        w.getDouble("percent"),
                        w.optLong("resetsAt", -1L).takeIf { it > 0 },
                    )
                },
                plan = o.optStringOrNull("plan"),
                error = o.optStringOrNull("error"),
                updatedAt = o.optLong("updatedAt"),
                nextPayment = o.optLong("nextPayment", -1L).takeIf { it > 0 },
                costUsd = o.optDouble("costUsd", -1.0).takeIf { it >= 0 },
            )
        }.getOrNull()
    }
}

fun JSONObject.optStringOrNull(k: String): String? =
    if (!has(k) || isNull(k)) null else optString(k).takeIf { it.isNotBlank() }

object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("usage", Context.MODE_PRIVATE)

    fun load(c: Context, s: Service): ServiceUsage? =
        prefs(c).getString(s.key, null)?.let { ServiceUsage.fromJson(it) }

    fun save(c: Context, s: Service, u: ServiceUsage) {
        prefs(c).edit().putString(s.key, u.toJson()).apply()
    }

    fun lastRefresh(c: Context): Long = prefs(c).getLong("lastRefresh", 0L)

    fun setLastRefresh(c: Context, t: Long) {
        prefs(c).edit().putLong("lastRefresh", t).apply()
    }
}
