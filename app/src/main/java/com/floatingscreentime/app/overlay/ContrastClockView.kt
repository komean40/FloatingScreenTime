package com.floatingscreentime.app.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.graphics.ColorUtils
import com.floatingscreentime.app.R
import kotlin.math.ceil

/** Transparent clock with a white-to-red fill and black outline; never reads other apps' pixels. */
class ContrastClockView(context: Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("monospace", Typeface.BOLD)
    }
    private var outlineWidth = 0f
    private val outline = Paint(fill).apply {
        color = Color.BLACK; style = Paint.Style.STROKE
        strokeWidth = outlineWidth; strokeJoin = Paint.Join.ROUND
    }
    var text: String = "00:00"
        set(value) {
            if (field == value) return
            field = value
            contentDescription = context.getString(R.string.overlay_description, value)
            requestLayout(); invalidate()
        }
    /** 0 is white, 1 is red. */
    var redness: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            fill.color = ColorUtils.blendARGB(Color.WHITE, Color.RED, value)
            invalidate()
        }
    /** Draws nothing so the content below is visible; the window itself stays attached. */
    var seeThrough: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    init {
        contentDescription = context.getString(R.string.overlay_description, text)
        val display = resources.displayMetrics
        updateScreenSize(display.widthPixels, display.heightPixels)
    }
    fun updateScreenSize(widthPx: Int, heightPx: Int) {
        val metrics = resources.displayMetrics
        val shortSideDp = minOf(widthPx, heightPx) / metrics.density
        val textSp = (22f * shortSideDp / 360f).coerceIn(18f, 28f)
        val sizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp, metrics)
        val strokePx = 3f * metrics.density * textSp / 22f
        if (fill.textSize == sizePx && outlineWidth == strokePx) return
        fill.textSize = sizePx; outline.textSize = sizePx
        outlineWidth = strokePx; outline.strokeWidth = strokePx
        val scale = metrics.density * textSp / 22f
        setPadding(ceil(4f * scale).toInt(), ceil(3f * scale).toInt(),
            ceil(4f * scale).toInt(), ceil(3f * scale).toInt())
        requestLayout(); invalidate()
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val metrics = fill.fontMetrics
        setMeasuredDimension(resolveSize(ceil(fill.measureText(text) + outlineWidth + paddingLeft + paddingRight).toInt(), widthMeasureSpec),
            resolveSize(ceil(metrics.descent - metrics.ascent + outlineWidth + paddingTop + paddingBottom).toInt(), heightMeasureSpec))
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (seeThrough) return
        val x = paddingLeft + outlineWidth / 2
        val baseline = paddingTop + outlineWidth / 2 - fill.fontMetrics.ascent
        canvas.drawText(text, x, baseline, outline)
        canvas.drawText(text, x, baseline, fill)
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.TextView"; info.text = text
    }
}
