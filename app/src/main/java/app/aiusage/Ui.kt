package app.aiusage

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

object Ui {
    const val BG = 0xFF0E0E11.toInt()
    const val CARD = 0xFF18181C.toInt()
    const val TEXT = 0xFFF4F4F5.toInt()
    const val DIM = 0xFF9C9CA3.toInt()
    const val FAINT = 0xFF6B6B73.toInt()
    const val TRACK = 0xFF2A2A30.toInt()
    const val WARN = 0xFFFF6B6B.toInt()
    const val AMBER = 0xFFF5B942.toInt()

    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).roundToInt()
    fun dpf(c: Context, v: Float) = v * c.resources.displayMetrics.density

    fun level(p: Double, accent: Int) = if (p >= 90) WARN else accent

    fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    fun pill(c: Context, label: String, color: Int, filled: Boolean = false, onClick: () -> Unit) =
        TextView(c).apply {
            text = label
            textSize = 14f
            typeface = medium
            gravity = Gravity.CENTER
            setPadding(dp(c, 16), dp(c, 9), dp(c, 16), dp(c, 9))
            val r = dpf(c, 20f)
            if (filled) {
                setTextColor(0xFF111113.toInt())
                background = RippleDrawable(ColorStateList.valueOf(0x33000000), rounded(color, r), null)
            } else {
                setTextColor(color)
                background = RippleDrawable(
                    ColorStateList.valueOf((color and 0x00FFFFFF) or 0x44000000),
                    rounded((color and 0x00FFFFFF) or 0x1F000000, r), null,
                )
            }
            isClickable = true
            setOnClickListener { onClick() }
        }
}

/** Circular gauge with the percentage in the middle. */
class RingView(c: Context) : View(c) {
    var color: Int = Ui.TEXT
    var caption: String = ""
    private var value = 0f
    private val rect = RectF()
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Ui.TRACK
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.TEXT; textAlign = Paint.Align.CENTER; typeface = Ui.bold
    }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.DIM; textAlign = Paint.Align.CENTER; typeface = Ui.medium
    }

    fun set(v: Float, animateFrom: Float?) {
        if (animateFrom == null) {
            value = v; invalidate(); return
        }
        ValueAnimator.ofFloat(animateFrom, v).apply {
            duration = 750
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { value = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val stroke = size * 0.085f
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        arc.color = Ui.level(value.toDouble(), color)
        val l = (width - size) / 2 + stroke / 2
        val t = (height - size) / 2 + stroke / 2
        rect.set(l, t, l + size - stroke, t + size - stroke)
        canvas.drawArc(rect, 0f, 360f, false, track)
        val sweep = 360f * value.coerceIn(0f, 100f) / 100f
        if (sweep > 0.5f) canvas.drawArc(rect, -90f, sweep, false, arc)

        num.textSize = size * 0.25f
        sub.textSize = size * 0.105f
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawText("${value.roundToInt()}%", cx, cy + num.textSize * 0.2f, num)
        if (caption.isNotEmpty()) canvas.drawText(caption, cx, cy + num.textSize * 0.2f + sub.textSize * 1.5f, sub)
    }
}

/** Thin rounded progress bar. */
class BarView(c: Context) : View(c) {
    var color: Int = Ui.TEXT
    var value: Float = 0f
        set(v) { field = v; invalidate() }
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val r = h / 2
        paint.color = Ui.TRACK
        rect.set(0f, 0f, width.toFloat(), h)
        canvas.drawRoundRect(rect, r, r, paint)
        val f = value.coerceIn(0f, 100f) / 100f
        if (f > 0f) {
            paint.color = Ui.level(value.toDouble(), color)
            rect.set(0f, 0f, maxOf(h, width * f), h)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}
