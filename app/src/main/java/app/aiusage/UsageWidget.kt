package app.aiusage

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.view.View
import android.widget.RemoteViews

class UsageWidget : AppWidgetProvider() {

    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val v = build(c)
        ids.forEach { m.updateAppWidget(it, v) }
        Scheduler.ensurePeriodic(c)
    }

    override fun onEnabled(c: Context) {
        Scheduler.ensurePeriodic(c)
        Scheduler.refreshNow(c)
    }

    override fun onReceive(c: Context, intent: Intent) {
        super.onReceive(c, intent)
        if (intent.action == ACTION_REFRESH) {
            val ids = ids(c)
            if (ids.isNotEmpty()) {
                val rv = RemoteViews(c.packageName, R.layout.widget)
                rv.setTextViewText(R.id.w_updated, "Updating…")
                AppWidgetManager.getInstance(c).partiallyUpdateAppWidget(ids, rv)
            }
            Scheduler.refreshNow(c)
        }
    }

    private class Slots(
        val reset: Int, val status: Int,
        val rows: List<IntArray>, // row, label, bar, percent
    )

    companion object {
        const val ACTION_REFRESH = "app.aiusage.REFRESH"
        private const val WARN = 0xFFFF6B6B.toInt()

        private val SLOTS = mapOf(
            Service.CLAUDE to Slots(
                R.id.c_reset, R.id.c_status,
                listOf(
                    intArrayOf(R.id.c_row1, R.id.c_lbl1, R.id.c_bar1, R.id.c_pct1),
                    intArrayOf(R.id.c_row2, R.id.c_lbl2, R.id.c_bar2, R.id.c_pct2),
                ),
            ),
            Service.CHATGPT to Slots(
                R.id.g_reset, R.id.g_status,
                listOf(
                    intArrayOf(R.id.g_row1, R.id.g_lbl1, R.id.g_bar1, R.id.g_pct1),
                    intArrayOf(R.id.g_row2, R.id.g_lbl2, R.id.g_bar2, R.id.g_pct2),
                ),
            ),
        )

        fun ids(c: Context): IntArray =
            AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, UsageWidget::class.java))

        fun updateAll(c: Context) {
            val ids = ids(c)
            if (ids.isNotEmpty()) AppWidgetManager.getInstance(c).updateAppWidget(ids, build(c))
        }

        fun build(c: Context): RemoteViews {
            val rv = RemoteViews(c.packageName, R.layout.widget)
            val last = Store.lastRefresh(c)
            rv.setTextViewText(R.id.w_updated, if (last > 0) Fmt.clock(c, last) else "")

            for (s in Service.entries) fill(c, rv, s, SLOTS.getValue(s))

            val open = PendingIntent.getActivity(
                c, 0, Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            rv.setOnClickPendingIntent(R.id.w_root, open)
            val refresh = PendingIntent.getBroadcast(
                c, 1, Intent(c, UsageWidget::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            rv.setOnClickPendingIntent(R.id.w_refresh, refresh)
            return rv
        }

        private fun fill(c: Context, rv: RemoteViews, s: Service, slots: Slots) {
            val u = Store.load(c, s)
            val windows = u?.windows.orEmpty()
            val message = when {
                u == null -> "Open the app to sign in"
                !u.signedIn -> "Signed out · open the app to sign in"
                windows.isEmpty() -> u.error ?: "No usage yet"
                else -> null
            }
            rv.setViewVisibility(slots.status, if (message != null) View.VISIBLE else View.GONE)
            rv.setTextViewText(slots.status, message ?: "")

            val first = windows.firstOrNull()
            val reset = first?.let { Fmt.resets(c, it.resetsAt) }
            rv.setTextViewText(slots.reset, if (reset != null) "resets $reset" else "")

            slots.rows.forEachIndexed { i, ids ->
                val w = windows.getOrNull(i)
                if (w == null) {
                    rv.setViewVisibility(ids[0], View.GONE)
                    return@forEachIndexed
                }
                rv.setViewVisibility(ids[0], View.VISIBLE)
                rv.setTextViewText(ids[1], Fmt.shortLabel(w.label))
                rv.setProgressBar(ids[2], 100, w.percent.toInt().coerceIn(0, 100), false)
                rv.setTextViewText(ids[3], Fmt.pct(w.percent))
                if (Build.VERSION.SDK_INT >= 31) {
                    val col = if (w.percent >= 90) WARN else s.color
                    rv.setColorStateList(ids[2], "setProgressTintList", ColorStateList.valueOf(col))
                }
            }
        }
    }
}
