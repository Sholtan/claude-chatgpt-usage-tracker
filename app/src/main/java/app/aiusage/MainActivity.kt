package app.aiusage

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var content: LinearLayout
    private lateinit var updated: TextView
    private lateinit var refreshPill: TextView
    private val cards = mutableMapOf<Service, LinearLayout>()
    private val shown = mutableMapOf<Service, Float>()
    private var widgetTip: View? = null
    private var refreshing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))

        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG); isFillViewport = true }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        // Solid band behind the status bar so scrolled content doesn't run under the clock and icons.
        val statusScrim = View(this).apply { setBackgroundColor(Ui.BG) }
        val root = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(statusScrim, FrameLayout.LayoutParams(-1, 0, Gravity.TOP))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            content.setPadding(dp(20), b.top + dp(24), dp(20), b.bottom + dp(28))
            statusScrim.layoutParams = statusScrim.layoutParams.apply { height = b.top }
            insets
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(text("Usage", 34f, Ui.TEXT, Ui.bold))
        updated = text("", 14f, Ui.DIM).also { titles.addView(it) }
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        refreshPill = Ui.pill(this, "Refresh", Ui.TEXT) { refresh() }
        header.addView(refreshPill)
        content.addView(header)

        for (s in Service.entries) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.rounded(Ui.CARD, Ui.dpf(context, 26f))
                setPadding(dp(20), dp(18), dp(20), dp(18))
            }
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
            cards[s] = card
        }

        widgetTip = buildWidgetTip().also {
            content.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        }

        setContentView(root)
        Scheduler.ensurePeriodic(this)
    }

    override fun onResume() {
        super.onResume()
        render(animate = shown.isEmpty())
        refresh()
    }

    private fun refresh() {
        if (refreshing) return
        refreshing = true
        refreshPill.text = "Updating…"
        lifecycleScope.launch {
            try {
                Refresh.all(applicationContext)
            } finally {
                refreshing = false
                refreshPill.text = "Refresh"
                render(animate = true)
            }
        }
    }

    private fun render(animate: Boolean) {
        updated.text = Fmt.ago(this, Store.lastRefresh(this))
        for (s in Service.entries) renderCard(s, cards.getValue(s), Store.load(this, s), animate)
    }

    private fun renderCard(s: Service, card: LinearLayout, u: ServiceUsage?, animate: Boolean) {
        card.removeAllViews()

        // Title row: ● Claude            [Max 20×]
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(View(this).apply { background = Ui.rounded(s.color, Ui.dpf(context, 5f)) },
            LinearLayout.LayoutParams(dp(10), dp(10)))
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        names.addView(text(s.title, 19f, Ui.TEXT, Ui.medium))
        names.addView(text(s.subtitle, 12f, Ui.FAINT))
        top.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        u?.plan?.takeIf { u.signedIn }?.let { plan ->
            top.addView(text(plan, 12f, s.color, Ui.medium).apply {
                background = Ui.rounded((s.color and 0x00FFFFFF) or 0x22000000, Ui.dpf(context, 12f))
                setPadding(dp(10), dp(4), dp(10), dp(4))
            })
        }
        card.addView(top)

        if (u == null || !u.signedIn) {
            card.addView(text("Sign in once and your limits will show up here and on the widget.", 14f, Ui.DIM).apply {
                setPadding(0, dp(14), 0, dp(14))
                setLineSpacing(0f, 1.15f)
            })
            card.addView(Ui.pill(this, "Sign in to ${s.title}", s.color, filled = true) { signIn(s) },
                LinearLayout.LayoutParams(-2, -2))
            return
        }

        val windows = u.windows
        val primary = windows.firstOrNull()
        if (primary != null) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(18), 0, dp(4))
            }
            val ring = RingView(this).apply { color = s.color; caption = "used" }
            val target = primary.percent.toFloat()
            ring.set(target, if (animate) shown[s] ?: 0f else null)
            shown[s] = target
            row.addView(ring, LinearLayout.LayoutParams(dp(112), dp(112)))

            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, 0, 0) }
            info.addView(text("${primary.label} limit", 17f, Ui.TEXT, Ui.medium))
            val left = (100 - primary.percent).coerceAtLeast(0.0)
            info.addView(text("${Fmt.pct(left)} left", 14f, Ui.level(primary.percent, s.color), Ui.medium).apply {
                setPadding(0, dp(4), 0, 0)
            })
            Fmt.resets(this, primary.resetsAt)?.let {
                info.addView(text(Fmt.resetPhrase(it), 13f, Ui.DIM)
                    .apply { setPadding(0, dp(2), 0, 0) })
            }
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(row)
        }

        for (w in windows.drop(1)) card.addView(barRow(s, w))

        when {
            windows.isEmpty() && u.error == null -> card.addView(text("No usage yet.", 14f, Ui.DIM).apply { setPadding(0, dp(14), 0, 0) })
            u.error != null -> card.addView(text("Couldn't update: ${u.error}", 13f, Ui.AMBER).apply { setPadding(0, dp(14), 0, 0) })
        }

        // Billing: next payment date and monthly cost
        val date = u.nextPayment?.let { java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.getDefault()).format(java.util.Date(it)) } ?: "—"
        val cost = u.costUsd?.let { "$" + (if (it % 1.0 == 0.0) it.toInt().toString() else "%.2f".format(it)) } ?: "—"
        card.addView(text("Next payment: $date · $cost", 13f, Ui.DIM).apply { setPadding(0, dp(16), 0, 0) })

        // Footer: updated time · sign out
        val foot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        foot.addView(text(if (u.updatedAt > 0) "Checked " + Fmt.clock(this, u.updatedAt) else "", 12f, Ui.FAINT),
            LinearLayout.LayoutParams(0, -2, 1f))
        foot.addView(text("Sign out", 12f, Ui.FAINT, Ui.medium).apply {
            setPadding(dp(8), dp(4), 0, dp(4))
            setOnClickListener {
                Fetcher.signOut(s)
                Store.save(this@MainActivity, s, ServiceUsage(false, updatedAt = System.currentTimeMillis()))
                shown.remove(s)
                UsageWidget.updateAll(this@MainActivity)
                render(animate = false)
            }
        })
        card.addView(foot)
    }

    private fun barRow(s: Service, w: UsageWindow): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(16), 0, 0) }
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        line.addView(text("${w.label} limit", 14f, Ui.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(text(Fmt.pct(w.percent), 14f, Ui.TEXT, Ui.medium))
        box.addView(line)
        box.addView(BarView(this).apply { color = s.color; value = w.percent.toFloat() },
            LinearLayout.LayoutParams(-1, dp(7)).apply { topMargin = dp(8) })
        Fmt.resets(this, w.resetsAt)?.let {
            box.addView(text(Fmt.resetPhrase(it), 12f, Ui.FAINT).apply { setPadding(0, dp(6), 0, 0) })
        }
        return box
    }

    /** A quiet "How to add the widget" button; tapping it unfolds numbered steps. */
    private fun buildWidgetTip(): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutTransition = android.animation.LayoutTransition()
        }
        val steps = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.CARD, Ui.dpf(context, 26f))
            setPadding(dp(20), dp(18), dp(20), dp(6))
            visibility = View.GONE
        }
        steps.addView(text("Add the widget", 16f, Ui.TEXT, Ui.medium).apply { setPadding(0, 0, 0, dp(6)) })
        listOf(
            "Long-press an empty spot on your home screen.",
            "Tap Widgets.",
            "Find Claude & ChatGPT Usage Tracker.",
            "Drag the widget onto your home screen.",
        ).forEachIndexed { i, line ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            row.addView(text("${i + 1}", 12f, Ui.TEXT, Ui.medium).apply {
                gravity = Gravity.CENTER
                background = Ui.rounded(Ui.TRACK, Ui.dpf(context, 11f))
            }, LinearLayout.LayoutParams(dp(22), dp(22)))
            row.addView(text(line, 14f, Ui.DIM).apply { setPadding(dp(12), 0, 0, 0) },
                LinearLayout.LayoutParams(0, -2, 1f))
            steps.addView(row)
        }
        steps.addView(text("It refreshes about every 15 minutes. Tap ↻ on the widget to update it right away.",
            12f, Ui.FAINT).apply { setPadding(0, dp(8), 0, dp(12)); setLineSpacing(0f, 1.15f) })

        lateinit var toggle: TextView
        toggle = Ui.pill(this, "How to add the widget", Ui.DIM) {
            val open = steps.visibility != View.VISIBLE
            steps.visibility = if (open) View.VISIBLE else View.GONE
            toggle.text = if (open) "Hide instructions" else "How to add the widget"
        }
        wrap.addView(toggle, LinearLayout.LayoutParams(-2, -2))
        wrap.addView(steps, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        return wrap
    }

    private fun signIn(s: Service) {
        startActivity(Intent(this, LoginActivity::class.java).putExtra(LoginActivity.EXTRA_SERVICE, s.name))
    }

    private fun text(t: String, size: Float, color: Int, face: android.graphics.Typeface? = null) =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(color)
            if (face != null) typeface = face
        }

    private fun dp(v: Int) = Ui.dp(this, v)
}
