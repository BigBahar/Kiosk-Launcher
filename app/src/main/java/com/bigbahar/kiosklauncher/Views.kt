package com.bigbahar.kiosklauncher

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

fun Context.dp(v: Float) = v * resources.displayMetrics.density
fun Context.dpi(v: Float) = dp(v).toInt()

/** Dark grey with a faint network of dots and lines, like the original screens. */
class WallpaperView(c: Context) : View(c) {
    private val bg = Paint()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = 34; strokeWidth = c.dp(1.2f); style = Paint.Style.STROKE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = 46 }
    private val nodes: List<PointF> = Random(11).let { r -> List(58) { PointF(r.nextFloat(), r.nextFloat()) } }
    private val big = Random(5).let { r -> nodes.indices.filter { r.nextInt(5) == 0 }.toSet() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        bg.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF38383E.toInt(), 0xFF2B2B30.toInt(), Shader.TileMode.CLAMP)
    }

    override fun onDraw(cv: Canvas) {
        cv.drawPaint(bg)
        val w = width.toFloat(); val h = height.toFloat()
        for ((i, a) in nodes.withIndex()) {
            val near = nodes.withIndex().filter { it.index != i }
                .sortedBy { hypot((it.value.x - a.x) * w, (it.value.y - a.y) * h) }.take(2)
            for (b in near) cv.drawLine(a.x * w, a.y * h, b.value.x * w, b.value.y * h, line)
        }
        for ((i, a) in nodes.withIndex()) cv.drawCircle(a.x * w, a.y * h, context.dp(if (i in big) 4.5f else 2.6f), dot)
    }
}

/** Two pages that snap into place. */
class SnapScroll(c: Context) : HorizontalScrollView(c) {
    var onPage: (Int) -> Unit = {}
    var page = 0
    private var flung = false
    init { isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; isFillViewport = true }
    private fun count() = ((getChildAt(0) as ViewGroup).childCount)

    fun snap(p: Int, smooth: Boolean = true) {
        page = p.coerceIn(0, (count() - 1).coerceAtLeast(0)) // Home can arrive before the pages exist
        if (smooth) smoothScrollTo(page * width, 0) else scrollTo(page * width, 0)
        onPage(page)
    }
    override fun fling(v: Int) { flung = true; snap(if (v > 600) page + 1 else if (v < -600) page - 1 else Math.round(scrollX / width.toFloat())) }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) flung = false
        val r = super.onTouchEvent(e)
        if ((e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) && !flung)
            snap(Math.round(scrollX / width.toFloat()))
        return r
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); post { snap(page, false) } }
}

/** 4 x 4 cells, laid out inside the free area. */
class GridPage(c: Context) : ViewGroup(c) {
    var padTop = 0; var padBottom = 0
    override fun onMeasure(wm: Int, hm: Int) {
        val w = MeasureSpec.getSize(wm); val h = MeasureSpec.getSize(hm)
        setMeasuredDimension(w, h)
        val cw = w / 4; val ch = (h - padTop - padBottom) / 4
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
    }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = (r - l) / 4; val rh = (b - t - padTop - padBottom) / 4
        for (i in 0 until childCount) getChildAt(i).layout((i % 4) * cw, padTop + (i / 4) * rh, (i % 4 + 1) * cw, padTop + (i / 4 + 1) * rh)
    }
}

class AppCell(c: Context, label: String, private val res: Resolved?, textColor: Int = Color.WHITE) : LinearLayout(c) {
    init {
        orientation = VERTICAL; gravity = Gravity.CENTER
        if (res != null) {
            val icon = ImageView(c).apply {
                val icon = res.icon
                if (icon != null) setImageDrawable(icon) else {
                    setImageDrawable(GradientDrawable().apply { cornerRadius = c.dp(16f); setColor(0x33FFFFFF) })
                    alpha = 0.55f
                }
            }
            addView(icon)
            addView(TextView(c).apply {
                text = label; setTextColor(textColor); textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                setShadowLayer(c.dp(2f), 0f, c.dp(1f), 0xCC000000.toInt()); alpha = if (res.info == null) 0.55f else 1f
                setPadding(c.dpi(6f), c.dpi(5f), c.dpi(6f), 0)
            })
        }
    }
    override fun onMeasure(wm: Int, hm: Int) {
        super.onMeasure(wm, hm)
        val h = MeasureSpec.getSize(hm); val w = MeasureSpec.getSize(wm)
        val s = min(h * 0.46f, context.dp(72f)).toInt().coerceAtMost((w * 0.7f).toInt())
        (getChildAt(0) as? ImageView)?.let { if (it.layoutParams?.width != s) it.layoutParams = LayoutParams(s, s) }
        super.onMeasure(wm, hm)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(140).start()
        }
        return super.onTouchEvent(e)
    }
}

class DotsView(c: Context) : View(c) {
    var count = 2; var current = 0
        set(v) { field = v; invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = c.dp(1.4f) }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dpi(22f) * count, context.dpi(22f))
    override fun onDraw(cv: Canvas) {
        val g = width / count.toFloat()
        for (i in 0 until count) {
            val x = g * i + g / 2; val y = height / 2f
            if (i == current) cv.drawCircle(x, y, context.dp(5.5f), fill) else cv.drawCircle(x, y, context.dp(3.6f), ring)
        }
    }
}

class InfoButton(c: Context) : View(c) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6EDEDF2.toInt() }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A40.toInt(); typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC); textAlign = Paint.Align.CENTER }
    override fun onDraw(cv: Canvas) {
        val r = min(width, height) / 2f
        cv.drawCircle(width / 2f, height / 2f, r, bg)
        t.textSize = r * 1.25f
        cv.drawText("i", width / 2f, height / 2f + r * 0.42f, t)
    }
}

/** Designed switch (no platform control). */
class Toggle(c: Context, on: Boolean, private val change: (Boolean) -> Unit) : View(c) {
    var on = on
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { isClickable = true; contentDescription = "switch"; setOnClickListener { this.on = !this.on; invalidate(); change(this.on) } }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dpi(46f), context.dpi(28f))
    override fun onDraw(cv: Canvas) {
        val h = height.toFloat(); val w = width.toFloat()
        p.color = if (on) 0xFF1A5FD8.toInt() else 0xFF8C98A8.toInt()
        cv.drawRoundRect(0f, h * 0.1f, w, h * 0.9f, h, h, p)
        p.color = Color.WHITE
        cv.drawCircle(if (on) w - h * 0.5f else h * 0.5f, h / 2f, h * 0.34f, p)
    }
}

/** Blue round icon with a white line drawing, for the system-settings list. */
class GlyphIcon(ctx: Context, private val kind: String) : View(ctx) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E5BD8.toInt() }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat(); val r = s / 2
        c.drawCircle(width / 2f, height / 2f, r, bg)
        c.save(); c.translate(width / 2f, height / 2f); c.scale(s, s)   // glyph space: -0.5..0.5
        ink.strokeWidth = 0.055f
        fun poly(vararg p: Float, close: Boolean = true, paint: Paint = ink) {
            val path = Path(); path.moveTo(p[0], p[1]); for (i in 2 until p.size step 2) path.lineTo(p[i], p[i + 1]); if (close) path.close(); c.drawPath(path, paint)
        }
        when (kind) {
            "wifi" -> { for (k in 1..3) { val q = 0.11f * k + 0.02f; c.drawArc(RectF(-q, 0.1f - q, q, 0.1f + q), 225f, 90f, false, ink) }; c.drawCircle(0f, 0.17f, 0.035f, fill) }
            "bluetooth" -> poly(-0.16f, -0.17f, 0.17f, 0.17f, 0f, 0.31f, 0f, -0.31f, 0.17f, -0.17f, -0.16f, 0.17f, close = false)
            "flight" -> poly(0f, -0.3f, 0.05f, -0.1f, 0.3f, 0.05f, 0.3f, 0.12f, 0.05f, 0.04f, 0.04f, 0.2f, 0.12f, 0.27f, 0.12f, 0.31f, 0f, 0.28f, -0.12f, 0.31f, -0.12f, 0.27f, -0.04f, 0.2f, -0.05f, 0.04f, -0.3f, 0.12f, -0.3f, 0.05f, -0.05f, -0.1f, paint = fill)
            "rotate" -> { c.drawArc(RectF(-0.2f, -0.2f, 0.2f, 0.2f), 40f, 270f, false, ink); poly(0.17f, -0.2f, 0.27f, -0.08f, 0.1f, -0.06f, paint = fill) }
            "display" -> { c.drawRoundRect(RectF(-0.14f, -0.25f, 0.14f, 0.25f), 0.04f, 0.04f, ink); c.drawRect(RectF(-0.06f, -0.13f, 0.06f, 0.03f), fill) }
            "eye" -> { c.drawCircle(-0.12f, 0.02f, 0.1f, ink); c.drawCircle(0.12f, 0.02f, 0.1f, ink); poly(-0.02f, 0f, 0.02f, 0f, close = false) }
            "lock" -> { c.drawRoundRect(RectF(-0.14f, -0.02f, 0.14f, 0.23f), 0.03f, 0.03f, fill); c.drawArc(RectF(-0.09f, -0.24f, 0.09f, 0.04f), 180f, 180f, false, ink); poly(-0.09f, -0.1f, -0.09f, -0.02f, close = false); poly(0.09f, -0.1f, 0.09f, -0.02f, close = false) }
            "sound" -> { poly(-0.22f, -0.07f, -0.12f, -0.07f, 0f, -0.18f, 0f, 0.18f, -0.12f, 0.07f, -0.22f, 0.07f, paint = fill); c.drawArc(RectF(-0.06f, -0.12f, 0.12f, 0.12f), -50f, 100f, false, ink); c.drawArc(RectF(-0.06f, -0.2f, 0.2f, 0.2f), -50f, 100f, false, ink) }
        }
        c.restore()
    }
}
