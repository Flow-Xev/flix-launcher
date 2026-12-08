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
        root.addView(WeatherScene(this, WeatherScene.kindFor(report), report.isDay), ViewGroup.LayoutParams(-1, -1))
        root.addView(View(this).apply { setBackgroundColor(0x33000000) }, ViewGroup.LayoutParams(-1, -1))

        fun text(s: String, size: Float, alpha: Float = 1f, bold: Boolean = false) = TextView(this).apply {
            this.text = s
            textSize = size
            setTextColor(Color.WHITE)
            this.alpha = alpha
            typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
            setShadowLayer(8f, 0f, 2f, 0x66000000)
        }
        fun glass(radius: Int = 22) = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = radius * dp
            setColor(0x33FFFFFF)
            setStroke(px(1), 0x33FFFFFF)
        }

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(56), px(36), px(56), px(24))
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

        // Big temperature row
        val big = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        big.addView(text(report.icon, 64f))
        big.addView(text("${t(report.temperature)}°", 84f, 1f, true).apply { setPadding(px(14), 0, px(18), 0) })
        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        side.addView(text(report.condition, 22f, 1f, true))
        val today = report.days.firstOrNull()
        side.addView(text("Feels like ${t(report.feelsLike)}°" + (today?.let { "   H ${t(it.high)}°  L ${t(it.low)}°" } ?: ""), 14f, 0.85f))
        big.addView(side)
        page.addView(big, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(6) })

        // Hourly strip
        if (report.hours.isNotEmpty()) {
            val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(10), px(12), px(10), px(12)) }
            report.hours.forEachIndexed { i, h ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    minimumWidth = px(78)
                    setPadding(px(8), px(4), px(8), px(4))
                }
                cell.addView(text(if (i == 0) "Now" else h.label, 12f, 0.8f))
                cell.addView(text(h.icon, 24f).apply { setPadding(0, px(4), 0, px(4)) })
                cell.addView(text("${t(h.temp)}°", 16f, 1f, true))
                cell.addView(text("💧${h.rain}%", 11f, if (h.rain >= 30) 0.95f else 0.45f))
                strip.addView(cell)
            }
            val scroller = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                isFocusable = true
                isFocusableInTouchMode = false
                background = glass()
                addView(strip)
                setOnKeyListener { v, code, ev ->
                    if (ev.action == KeyEvent.ACTION_DOWN && (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_LEFT)) {
                        (v as HorizontalScrollView).smoothScrollBy(if (code == KeyEvent.KEYCODE_DPAD_RIGHT) px(240) else -px(240), 0); true
                    } else false
                }
            }
            page.addView(text("HOURLY", 11f, 0.6f).apply { letterSpacing = 0.15f }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(14); bottomMargin = px(6) })
            page.addView(scroller, LinearLayout.LayoutParams(-1, -2))
        }

        // Details + outlook side by side
        val lower = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun card(title: String): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass()
            setPadding(px(18), px(14), px(18), px(14))
            addView(text(title, 11f, 0.6f).apply { letterSpacing = 0.15f })
        }
        val details = card("DETAILS")
        fun row(k: String, v: String) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(6), 0, 0)
            addView(text(k, 13f, 0.75f), LinearLayout.LayoutParams(0, -2, 1f))
            addView(text(v, 13f, 1f, true))
        }
        val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
        details.addView(row("Chance of rain", "${report.rainChance}%"))
        details.addView(row("Humidity", "${report.humidity}%"))
        details.addView(row("Wind", "${report.windKmh} km/h"))
        report.sunrise?.let { details.addView(row("Sunrise", clock.format(it))) }
        report.sunset?.let { details.addView(row("Sunset", clock.format(it))) }
        lower.addView(details, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(14) })

        val outlook = card("NEXT DAYS")
        report.days.forEach { d ->
            outlook.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(5), 0, 0)
                addView(text(d.name, 13f, 0.9f), LinearLayout.LayoutParams(px(70), -2))
                addView(text(d.icon, 18f), LinearLayout.LayoutParams(px(40), -2))
                addView(text("${t(d.high)}°", 14f, 1f, true), LinearLayout.LayoutParams(px(44), -2))
                addView(text("${t(d.low)}°", 14f, 0.6f))
            })
        }
        lower.addView(outlook, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(lower, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14) })
        page.addView(text("Units: $unit · Back to return", 10f, 0.4f), LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(10) })

        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        root.isFocusable = true
        root.requestFocus()
        page.alpha = 0f
        page.translationY = 18 * dp
        page.animate().alpha(1f).translationY(0f).setDuration(450).start()
    }
}
