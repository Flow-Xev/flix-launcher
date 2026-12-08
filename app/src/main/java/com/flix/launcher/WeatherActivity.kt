package com.flix.launcher

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Full weather screen, opened from the weather chip on the home screen: an animated sky for the
 * current conditions, a big temperature, an hourly strip, the 3-day outlook and details.
 */
class WeatherActivity : Activity() {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = Weather.last
        if (report == null) { finish(); return }
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val fahrenheit = FlixSettings.get(this, FlixSettings.UNITS) == "f"
        fun t(c: Int) = if (fahrenheit) (c * 9f / 5f + 32f).roundToInt() else c
        val unit = if (fahrenheit) "°F" else "°C"

        val root = FrameLayout(this)
        backdrop?.let { b ->
            root.addView(android.widget.ImageView(this).apply { setImageBitmap(b); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }, ViewGroup.LayoutParams(-1, -1))
        } ?: root.setBackgroundColor(0xFF101828.toInt())
        // The animated sky is a tint over the blurred home screen.
        root.addView(WeatherScene(this, WeatherScene.kindFor(report), report.isDay).apply { alpha = 0.5f }, ViewGroup.LayoutParams(-1, -1))
        root.addView(View(this).apply { setBackgroundColor(0x40000814) }, ViewGroup.LayoutParams(-1, -1))

        fun text(s: String, size: Float, alpha: Float = 1f, bold: Boolean = false) = TextView(this).apply {
            this.text = s
            textSize = size
            setTextColor(Color.WHITE)
            this.alpha = alpha
            typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
            setShadowLayer(8f, 0f, 2f, 0x66000000)
        }
        fun glass(radius: Int = 24) = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(0x42FFFFFF, 0x1CFFFFFF, 0x26FFFFFF),
        ).apply {
            cornerRadius = radius * dp
            setStroke(px(1), 0x4DFFFFFF)
        }

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(40), px(22), px(40), px(22))
        }

        // Header: place and date
        page.addView(text(report.place.ifBlank { "Weather" }, 22f, 0.95f, true))
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text(SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(java.util.Date()), 13f, 0.7f),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("↻  Refresh", 13f, 0.95f, true).apply {
                setPadding(px(16), px(9), px(16), px(9))
                background = glass(18)
                isFocusable = true
                isClickable = true
                setOnClickListener {
                    isEnabled = false
                    this.text = "Refreshing…"
                    Thread {
                        Weather.fetch(FlixSettings.weatherCity(this@WeatherActivity), FlixSettings.weatherCoords(this@WeatherActivity))
                        runOnUiThread { if (!isFinishing) recreate() }
                    }.start()
                }
            })
        }
        page.addView(header)

        fun card() = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass()
            setPadding(px(18), px(12), px(18), px(12))
        }
        fun icon(s: String, day: Boolean = true) = WeatherIcon(this).apply { set(s, day) }
        fun wide(weight: Float, end: Int = 0) = LinearLayout.LayoutParams(0, -1, weight).apply { marginEnd = px(end) }
        val today = report.days.firstOrNull()

        val upper = LinearLayout(this)
        val hero = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        hero.addView(icon(report.icon, report.isDay), LinearLayout.LayoutParams(px(140), px(140)))
        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), 0, 0, 0) }
        side.addView(text("${t(report.temperature)}°", 76f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); includeFontPadding = false })
        side.addView(text(report.condition, 20f, 1f, true))
        side.addView(text("Feels like ${t(report.feelsLike)}°" + (today?.let { "   H ${t(it.high)}°  L ${t(it.low)}°" } ?: ""), 13f, 0.8f))
        hero.addView(side)
        upper.addView(hero, wide(1.2f, 12))

        val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
        val facts = listOf(
            "Chance of rain" to "${report.rainChance}%", "Humidity" to "${report.humidity}%",
            "Wind" to "${report.windKmh} km/h", "Feels like" to "${t(report.feelsLike)}$unit",
            "Sunrise" to (report.sunrise?.let { clock.format(it) } ?: "–"), "Sunset" to (report.sunset?.let { clock.format(it) } ?: "–"),
        )
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        facts.chunked(2).forEachIndexed { r, pair ->
            val line = LinearLayout(this)
            pair.forEachIndexed { i, (k, v) ->
                val tile = card().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), 0, px(16), 0) }
                tile.addView(text(k, 11f, 0.7f))
                tile.addView(text(v, 20f, 1f, true))
                line.addView(tile, wide(1f, if (i == 0) 10 else 0))
            }
            grid.addView(line, LinearLayout.LayoutParams(-1, 0, 1f).apply { if (r > 0) topMargin = px(10) })
        }
        upper.addView(grid, wide(1f))
        page.addView(upper, LinearLayout.LayoutParams(-1, 0, 1.15f).apply { topMargin = px(12) })

        val lower = LinearLayout(this)
        val hourly = card().apply { setPadding(px(10), px(10), px(10), px(8)) }
        hourly.addView(text("Hourly", 13f, 0.85f, true).apply { setPadding(px(8), 0, 0, 0) })
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(px(32))
            isFillViewport = true
            isFocusable = true
            addView(HourlyChart(this@WeatherActivity, report.hours, ::t))
            setOnKeyListener { v, code, ev ->
                if (ev.action == KeyEvent.ACTION_DOWN && (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_LEFT)) {
                    (v as HorizontalScrollView).smoothScrollBy(if (code == KeyEvent.KEYCODE_DPAD_RIGHT) px(192) else -px(192), 0); true
                } else false
            }
        }
        hourly.addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f))
        lower.addView(hourly, wide(1.6f, 12))

        val outlook = card()
        outlook.addView(text("Next days", 13f, 0.85f, true))
        report.days.forEach { d ->
            outlook.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(text(d.name, 14f, 0.95f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(icon(d.icon), LinearLayout.LayoutParams(px(36), px(36)).apply { marginEnd = px(14) })
                addView(text("${t(d.high)}°", 15f, 1f, true), LinearLayout.LayoutParams(px(42), -2))
                addView(text("${t(d.low)}°", 15f, 0.6f), LinearLayout.LayoutParams(px(38), -2))
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        lower.addView(outlook, wide(1f))
        page.addView(lower, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = px(12) })

        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        scroller.requestFocus()
        page.alpha = 0f
        page.translationY = 18 * dp
        page.animate().alpha(1f).translationY(0f).setDuration(450).start()
    }

    companion object {
        /** Blurred picture of the home screen, shown behind the frosted panels. */
        var backdrop: android.graphics.Bitmap? = null

        fun open(from: Activity, launch: () -> Unit) {
            val view = from.window.decorView
            if (view.width == 0) { backdrop = null; launch(); return }
            val shot = android.graphics.Bitmap.createBitmap(view.width / 12, view.height / 12, android.graphics.Bitmap.Config.ARGB_8888)
            runCatching {
                android.view.PixelCopy.request(from.window, shot, { result ->
                    backdrop = if (result == android.view.PixelCopy.SUCCESS) blur(shot) else null
                    launch()
                }, android.os.Handler(android.os.Looper.getMainLooper()))
            }.onFailure { backdrop = null; launch() }
        }

        private fun blur(src: android.graphics.Bitmap): android.graphics.Bitmap {
            val w = src.width
            val h = src.height
            var a = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
            var b = IntArray(w * h)
            repeat(6) { pass ->
                val across = pass % 2 == 0
                for (y in 0 until h) for (x in 0 until w) {
                    var r = 0; var g = 0; var bl = 0
                    for (k in -4..4) {
                        val c = if (across) a[y * w + (x + k).coerceIn(0, w - 1)] else a[(y + k).coerceIn(0, h - 1) * w + x]
                        r += c shr 16 and 255; g += c shr 8 and 255; bl += c and 255
                    }
                    b[y * w + x] = (255 shl 24) or (r / 9 shl 16) or (g / 9 shl 8) or (bl / 9)
                }
                a = b.also { b = a }
            }
            return android.graphics.Bitmap.createBitmap(a, w, h, android.graphics.Bitmap.Config.ARGB_8888)
        }
    }
}

/** Hour by hour: time, icon, a temperature curve and the chance of rain. */
private class HourlyChart(context: android.content.Context, private val hours: List<Weather.Hour>, private val t: (Int) -> Int) : View(context) {
    private val dp = resources.displayMetrics.density
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((hours.size * 64 * dp).toInt(), MeasureSpec.getSize(h))

    override fun onDraw(c: android.graphics.Canvas) {
        if (hours.isEmpty()) return
        val low = hours.minOf { it.temp }
        val span = (hours.maxOf { it.temp } - low).coerceAtLeast(1)
        val step = width / hours.size.toFloat()
        val top = 70 * dp
        val bottom = (height - 24 * dp).coerceAtLeast(top)
        fun y(temp: Int) = bottom - (temp - low) / span.toFloat() * (bottom - top)
        fun label(s: String, x: Float, y: Float, size: Float, color: Int) {
            paint.textSize = size * dp; paint.color = color
            c.drawText(s, x, y, paint)
        }
        paint.strokeWidth = 2.5f * dp
        hours.forEachIndexed { i, h ->
            val x = step * (i + 0.5f)
            if (i > 0) { paint.color = 0xAAFFD180.toInt(); c.drawLine(x - step, y(hours[i - 1].temp), x, y(h.temp), paint) }
        }
        hours.forEachIndexed { i, h ->
            val x = step * (i + 0.5f)
            label(if (i == 0) "Now" else h.label, x, 14 * dp, 11f, 0xCCFFFFFF.toInt())
            WeatherIcon.draw(c, h.icon, true, x, 35 * dp, 32 * dp, 0f)
            paint.color = -1
            c.drawCircle(x, y(h.temp), 3.5f * dp, paint)
            label("${t(h.temp)}°", x, y(h.temp) - 8 * dp, 13f, -1)
            label("${h.rain}%", x, height - 6 * dp, 10f, if (h.rain >= 30) 0xFF81D4FA.toInt() else 0x80FFFFFF.toInt())
        }
    }
}
