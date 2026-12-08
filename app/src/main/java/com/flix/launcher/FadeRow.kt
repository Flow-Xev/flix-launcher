package com.flix.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A RecyclerView whose edge fades are measured against its real content viewport,
 * not the outer width of the dock or the first/last item's measured width.
 *
 * The mask is recalculated when the viewport changes and its scrollability is read
 * on every draw. This keeps the fade correct after data updates, focus-driven
 * scrolling, RTL changes, resizing and different screen densities.
 */
class FadeRow @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : RecyclerView(context, attrs) {

    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    private val density = resources.displayMetrics.density
    private val preferredFadePx = 48f * density
    private val minimumFadePx = 24f * density
    private var cachedShader: LinearGradient? = null
    private var cachedKey: FadeKey? = null

    private data class FadeKey(
        val width: Int,
        val left: Int,
        val right: Int,
        val fadeLeft: Boolean,
        val fadeRight: Boolean,
        val fadeWidth: Int
    )

    init {
        // The content viewport is the padded interior. Children must not paint
        // underneath the padding, otherwise the fade appears detached from them.
        clipToPadding = true
        clipChildren = true
        isHorizontalFadingEdgeEnabled = false
    }

    override fun dispatchDraw(canvas: Canvas) {
        val viewWidth = width
        val viewHeight = height
        val contentLeft = paddingLeft.coerceIn(0, viewWidth)
        val contentRight = (viewWidth - paddingRight).coerceIn(contentLeft, viewWidth)
        val contentWidth = contentRight - contentLeft

        if (viewWidth <= 0 || viewHeight <= 0 || contentWidth <= 1) {
            super.dispatchDraw(canvas)
            return
        }

        // canScrollHorizontally reflects the current layout direction and actual
        // adapter/layout-manager range; no assumptions about item count or width.
        val fadeLeft = canScrollHorizontally(-1)
        val fadeRight = canScrollHorizontally(1)
        if (!fadeLeft && !fadeRight) {
            cachedKey = null
            cachedShader = null
            super.dispatchDraw(canvas)
            return
        }

        // Scale down on narrow displays so both fades can never overlap.
        val fadeWidth = min(preferredFadePx, contentWidth / 3f)
            .coerceAtLeast(min(minimumFadePx, contentWidth / 4f))
            .roundToInt()
        val key = FadeKey(viewWidth, contentLeft, contentRight, fadeLeft, fadeRight, fadeWidth)
        if (key != cachedKey) {
            cachedShader = createMask(key)
            cachedKey = key
        }

        val saveCount = canvas.saveLayer(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat(), null)
        super.dispatchDraw(canvas)
        maskPaint.shader = cachedShader
        canvas.drawRect(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat(), maskPaint)
        canvas.restoreToCount(saveCount)
        maskPaint.shader = null
    }

    private fun createMask(key: FadeKey): LinearGradient {
        val viewportWidth = (key.right - key.left).toFloat()
        val fadeFraction = (key.fadeWidth / viewportWidth).coerceIn(0.01f, 0.32f)
        // A soft two-stage alpha ramp avoids the harsh cut-off of a single linear
        // fade while keeping the centre of every tile fully opaque.
        val inner = (fadeFraction * 0.22f).coerceAtMost(fadeFraction * 0.5f)
        val positions = floatArrayOf(
            0f,
            inner,
            fadeFraction,
            1f - fadeFraction,
            1f - inner,
            1f
        )
        val opaque = 0xFF000000.toInt()
        val soft = 0xD9000000.toInt()
        val transparent = 0x00000000
        val colors = intArrayOf(
            if (key.fadeLeft) transparent else opaque,
            if (key.fadeLeft) soft else opaque,
            opaque,
            opaque,
            if (key.fadeRight) soft else opaque,
            if (key.fadeRight) transparent else opaque
        )
        return LinearGradient(
            key.left.toFloat(), 0f,
            key.right.toFloat(), 0f,
            colors, positions, Shader.TileMode.CLAMP
        )
    }

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        // Scrollability can change even when the measured size does not.
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedKey = null
        cachedShader = null
    }

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        cachedKey = null
        cachedShader = null
        invalidate()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (changed) {
            cachedKey = null
            cachedShader = null
        }
        invalidate()
    }
}

/** Keeps focused items out of the fade zone without overscrolling at either end. */
class FadeRowLayout(context: Context) : LinearLayoutManager(context, HORIZONTAL, false) {
    override fun requestChildRectangleOnScreen(
        parent: RecyclerView,
        child: View,
        rect: Rect,
        immediate: Boolean,
        focusedChildVisible: Boolean
    ): Boolean {
        val density = parent.resources.displayMetrics.density
        val viewportWidth = (parent.width - parent.paddingLeft - parent.paddingRight).coerceAtLeast(0)
        val room = min((48f * density).roundToInt(), viewportWidth / 3)
        // rect is in child-local coordinates; keep it in that coordinate space.
        val safeRect = Rect(rect.left - room, rect.top, rect.right + room, rect.bottom)
        return super.requestChildRectangleOnScreen(
            parent, child, safeRect, immediate, focusedChildVisible
        )
    }
}
