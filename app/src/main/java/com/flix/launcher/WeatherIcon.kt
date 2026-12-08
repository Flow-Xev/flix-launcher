package com.flix.launcher

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.*

/** Hand-drawn, gently animated weather icon, in place of the flat system emoji. */
class WeatherIcon(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private var icon = ""
    private var day = true
    private val tick = Runnable { invalidate() }

    fun set(icon: String, day: Boolean = true) { this.icon = icon; this.day = day; invalidate() }

    override fun onDraw(c: Canvas) {
        draw(c, icon, day, width / 2f, height / 2f, min(width, height).toFloat(), (System.currentTimeMillis() % 600_000) / 1000f)
        removeCallbacks(tick)
        if (isShown) postDelayed(tick, 40)
    }

    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    companion object {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        private fun shade(y0: Float, y1: Float, a: Long, b: Long) {
            p.color = -1
            p.shader = LinearGradient(0f, y0, 0f, y1, a.toInt(), b.toInt(), Shader.TileMode.CLAMP)
        }

        fun draw(c: Canvas, icon: String, day: Boolean, x: Float, y: Float, s: Float, t: Float) {
            val clear = "☀" in icon
            val partly = "⛅" in icon || "🌤" in icon || "🌦" in icon
            val rain = "🌧" in icon || "🌦" in icon
            val snow = "🌨" in icon
            val storm = "⛈" in icon
            val fog = "🌫" in icon
            p.style = Paint.Style.FILL
            if (clear || partly) {
                val cx = if (clear) x else x + s * .14f
                val cy = if (clear) y else y - s * .14f
                val r = s * if (clear) .24f else .19f
                p.shader = RadialGradient(cx, cy, r * 2f, if (day) 0x77FFC107 else 0x55B3C5FF, 0, Shader.TileMode.CLAMP)
                p.color = -1
                c.drawCircle(cx, cy, r * 2f, p)
                if (day) {
                    shade(cy - r, cy + r, 0xFFFFE566, 0xFFFF9800)
                    c.drawCircle(cx, cy, r, p)
                    p.shader = null; p.color = 0xFFFFCA28.toInt()
                    p.strokeWidth = s * .045f; p.strokeCap = Paint.Cap.ROUND
                    for (i in 0 until 8) {
                        val a = t * .4f + i * PI.toFloat() / 4
                        c.drawLine(cx + cos(a) * r * 1.35f, cy + sin(a) * r * 1.35f, cx + cos(a) * r * 1.7f, cy + sin(a) * r * 1.7f, p)
                    }
                } else {
                    val moon = Path().apply { addCircle(cx, cy, r * 1.2f, Path.Direction.CW) }
                    moon.op(Path().apply { addCircle(cx + r * .65f, cy - r * .45f, r, Path.Direction.CW) }, Path.Op.DIFFERENCE)
                    shade(cy - r, cy + r, 0xFFFFFFFF, 0xFFAFC0FF)
                    c.drawPath(moon, p)
                }
            }
            if (!clear) {
                val dx = x + sin(t * .9f) * s * .025f - if (partly) s * .06f else 0f
                val cy = y + if (rain || snow || storm) -s * .06f else s * .06f
                val cloud = Path().apply {
                    addRoundRect(dx - s * .38f, cy - s * .04f, dx + s * .38f, cy + s * .24f, s * .14f, s * .14f, Path.Direction.CW)
                    addCircle(dx - s * .13f, cy - s * .02f, s * .17f, Path.Direction.CW)
                    addCircle(dx + s * .12f, cy + s * .02f, s * .13f, Path.Direction.CW)
                }
                if (storm || "🌧" in icon) shade(cy - s * .2f, cy + s * .24f, 0xFFCFD8E8, 0xFF68789A)
                else shade(cy - s * .2f, cy + s * .24f, 0xFFFFFFFF, 0xFFB9CBE8)
                c.drawPath(cloud, p)
                p.shader = null
                if (rain || snow) for (i in 0 until 3) {
                    val f = (t * (if (snow) .5f else 1.4f) + i * .33f) % 1f
                    val px = dx - s * .2f + i * s * .2f
                    val py = cy + s * .28f + f * s * .16f
                    p.color = if (snow) -1 else 0xFF5EC8FF.toInt()
                    p.strokeWidth = s * .055f; p.strokeCap = Paint.Cap.ROUND
                    if (snow) c.drawCircle(px, py, s * .035f, p) else c.drawLine(px, py, px - s * .03f, py + s * .08f, p)
                }
                if (storm) {
                    p.color = 0xFFFFD54F.toInt()
                    c.drawPath(Path().apply {
                        moveTo(dx + s * .04f, cy + s * .1f); lineTo(dx - s * .13f, cy + s * .34f); lineTo(dx - s * .01f, cy + s * .33f)
                        lineTo(dx - s * .06f, cy + s * .52f); lineTo(dx + s * .14f, cy + s * .25f); lineTo(dx + s * .02f, cy + s * .26f); close()
                    }, p)
                }
                if (fog) {
                    p.color = 0xCCE3EAF5.toInt(); p.strokeWidth = s * .06f; p.strokeCap = Paint.Cap.ROUND
                    for (i in 0 until 2) {
                        val off = sin(t + i * 2f) * s * .07f
                        c.drawLine(x - s * .3f + off, y + s * (.37f + i * .1f), x + s * .3f + off, y + s * (.37f + i * .1f), p)
                    }
                }
            }
            p.shader = null
        }
    }
}
