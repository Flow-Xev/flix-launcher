package com.flix.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

/** Animated sky behind the weather screen: day/night gradient, drifting clouds, rain, snow or stars. */
class WeatherScene(context: Context, private val kind: Kind, private val day: Boolean) : View(context) {
    enum class Kind { CLEAR, CLOUDS, RAIN, SNOW, STORM, FOG }

    private class Drop(var x: Float, var y: Float, val speed: Float, val size: Float)

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rnd = Random(7)
    private val drops = List(if (kind == Kind.RAIN || kind == Kind.STORM) 120 else if (kind == Kind.SNOW) 90 else 0) {
        Drop(rnd.nextFloat(), rnd.nextFloat(), 0.4f + rnd.nextFloat() * 0.8f, 0.6f + rnd.nextFloat())
    }
    private val stars = List(if (!day && kind != Kind.RAIN && kind != Kind.STORM) 70 else 0) {
        Triple(rnd.nextFloat(), rnd.nextFloat() * 0.6f, 0.5f + rnd.nextFloat() * 1.5f)
    }
    private var t = 0f
    private var flash = 0f
    private var lastFrame = 0L
    private var shader: LinearGradient? = null

    private fun sky(): Pair<Int, Int> = when {
        !day -> when (kind) {
            Kind.CLEAR -> 0xFF050A1F.toInt() to 0xFF1B2A5A.toInt()
            else -> 0xFF0B1020.toInt() to 0xFF2A3350.toInt()
        }
        else -> when (kind) {
            Kind.CLEAR -> 0xFF1565C0.toInt() to 0xFF64B5F6.toInt()
            Kind.CLOUDS -> 0xFF4A6580.toInt() to 0xFF9DB4C8.toInt()
            Kind.RAIN, Kind.STORM -> 0xFF1F2A3A.toInt() to 0xFF4C5F73.toInt()
            Kind.SNOW -> 0xFF6C8299.toInt() to 0xFFC9D6E2.toInt()
            Kind.FOG -> 0xFF7A8794.toInt() to 0xFFB8C2CB.toInt()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val (top, bottom) = sky()
        shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1e9f).coerceAtMost(0.05f)
        lastFrame = now
        t += dt
        val w = width.toFloat()
        val h = height.toFloat()
        paint.shader = shader
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        paint.color = 0xFFFFFFFF.toInt()
        for ((x, y, r) in stars) {
            paint.alpha = (120 + 120 * sin(t * 1.5f + x * 20f)).toInt().coerceIn(40, 255)
            c.drawCircle(x * w, y * h, r * density, paint)
        }
        // Sun or moon glow
        if (kind == Kind.CLEAR || kind == Kind.CLOUDS) {
            paint.color = if (day) 0x55FFE082 else 0x33DDE6FF
            c.drawCircle(w * 0.8f, h * 0.2f, 120 * density + 6 * density * sin(t), paint)
            paint.color = if (day) 0xFFFFF3C4.toInt() else 0xFFEEF2FF.toInt()
            c.drawCircle(w * 0.8f, h * 0.2f, 42 * density, paint)
        }
        // Clouds drifting right to left
        if (kind != Kind.CLEAR) {
            val dark = kind == Kind.RAIN || kind == Kind.STORM
            for (i in 0 until 7) {
                val speed = 12f + i * 4f
                val x = ((w + 400 * density) - ((t * speed * density + i * 260 * density) % (w + 400 * density))) - 200 * density
                val y = h * (0.08f + 0.07f * (i % 4))
                paint.color = if (dark) 0x66303A48 else if (day) 0x55FFFFFF else 0x33AAB4C8
                c.drawOval(x - 150 * density, y, x + 150 * density, y + 70 * density, paint)
                c.drawOval(x - 90 * density, y - 28 * density, x + 80 * density, y + 50 * density, paint)
            }
        }
        if (kind == Kind.FOG) {
            paint.color = 0x22FFFFFF
            for (i in 0 until 4) c.drawRect(0f, h * (0.3f + i * 0.15f) + 14 * density * sin(t * 0.4f + i), w, h * (0.38f + i * 0.15f), paint)
        }
        // Rain and snow
        for (d in drops) {
            d.y += dt * d.speed * (if (kind == Kind.SNOW) 0.12f else 0.9f)
            if (kind == Kind.SNOW) d.x += sin(t + d.y * 8f) * dt * 0.02f
            if (d.y > 1f) { d.y = -0.05f; d.x = rnd.nextFloat() }
            if (kind == Kind.SNOW) {
                paint.color = 0xCCFFFFFF.toInt()
                c.drawCircle(d.x * w, d.y * h, 2.2f * d.size * density, paint)
            } else {
                paint.color = 0x88B6D4F2.toInt()
                paint.strokeWidth = 1.4f * density
                c.drawLine(d.x * w, d.y * h, d.x * w - 6 * density, d.y * h + 18 * density * d.size, paint)
            }
        }
        if (kind == Kind.STORM) {
            if (flash <= 0f && rnd.nextFloat() < 0.004f) flash = 1f
            if (flash > 0f) {
                paint.color = ((flash * 90).toInt() shl 24) or 0xFFFFFF
                c.drawRect(0f, 0f, w, h, paint)
                flash -= dt * 4f
            }
        }
        postInvalidateOnAnimation()
    }

    companion object {
        /** Scene for a WMO / WorldWeatherOnline icon and condition text. */
        fun kindFor(report: Weather.Report): Kind {
            val c = report.condition.lowercase()
            return when {
                "thunder" in c || "storm" in c -> Kind.STORM
                "snow" in c || "sleet" in c || "blizzard" in c || "ice" in c -> Kind.SNOW
                "rain" in c || "drizzle" in c || "shower" in c -> Kind.RAIN
                "fog" in c || "mist" in c || "haze" in c -> Kind.FOG
                "cloud" in c || "overcast" in c -> Kind.CLOUDS
                else -> Kind.CLEAR
            }
        }
    }
}
