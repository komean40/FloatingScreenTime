package com.floatingscreentime.app.overlay

import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.view.*
import com.floatingscreentime.app.data.WidgetPosition
import com.floatingscreentime.app.data.WidgetSettings

class OverlayController(private val context: Context, private val moved: (Boolean, WidgetPosition) -> Unit) {
    private val manager = context.getSystemService(WindowManager::class.java)
    private var label: ContrastClockView? = null
    private var params: WindowManager.LayoutParams? = null
    private var settings = WidgetSettings()
    private var wide = false
    private var dragging = false
    private var seeThrough = false
    private val density get() = context.resources.displayMetrics.density
    private fun limits(): Pair<Int, Int> {
        @Suppress("DEPRECATION")
        val display = context.resources.displayMetrics
        val rect = if (Build.VERSION.SDK_INT >= 30) manager.currentWindowMetrics.bounds else
            android.graphics.Rect(0, 0, display.widthPixels, display.heightPixels)
        return rect.width() to rect.height()
    }
    private fun insets(): android.graphics.Rect {
        if (Build.VERSION.SDK_INT >= 30) {
            val value = manager.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return android.graphics.Rect(value.left, value.top, value.right, value.bottom)
        }
        return android.graphics.Rect(0, (24 * density).toInt(), 0, (24 * density).toInt())
    }

    private fun applyTouchMode(layout: WindowManager.LayoutParams) {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        // While see-through, any touch still reaches the app below and is also reported here to restore the clock.
        if (seeThrough) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        layout.flags = flags
        layout.alpha = if (seeThrough && Build.VERSION.SDK_INT >= 31)
            minOf(.8f, context.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch)
            else 1f
    }
    private fun setSeeThrough(value: Boolean) {
        val view = label ?: return
        val layout = params ?: return
        if (seeThrough == value) return
        seeThrough = value
        view.seeThrough = value
        applyTouchMode(layout)
        manager.updateViewLayout(view, layout)
    }

    @android.annotation.SuppressLint("RtlHardcoded") // Persisted coordinates use absolute left-origin pixels.
    fun render(visible: Boolean, text: String, redness: Float, value: WidgetSettings) {
        settings = value
        if (!visible) { hide(); return }
        val isWide = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val directionChanged = wide != isWide
        wide = isWide
        val view = label ?: ContrastClockView(context).apply {
            setOnTouchListener { view, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    setSeeThrough(false)
                    return@setOnTouchListener true
                }
                val handled = handleTouch(event)
                if (event.actionMasked == MotionEvent.ACTION_UP && tapping) view.performClick()
                handled
            }
            // Unlocked touches only move the clock; locked taps make it see-through.
            setOnClickListener { if (settings.movementLocked) setSeeThrough(true) }
        }.also { label = it }
        val created = params == null
        val layout = params ?: WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            0, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            title = "FloatingScreenTimeOverlay"
        }.also { params = it }
        applyTouchMode(layout)
        view.redness = redness
        if (view.text.toString() != text) view.text = text
        val (width, height) = limits()
        view.updateScreenSize(width, height)
        view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val inset = insets()
        val maxX = (width - inset.left - inset.right - view.measuredWidth).coerceAtLeast(0)
        val maxY = (height - inset.top - inset.bottom - view.measuredHeight).coerceAtLeast(0)
        if (created || directionChanged) {
            val position = if (wide) value.landscape else value.portrait
            layout.x = (maxX * position.x).toInt(); layout.y = (maxY * position.y).toInt()
        }
        layout.x = layout.x.coerceIn(0, maxX); layout.y = layout.y.coerceIn(0, maxY)
        try {
            if (created) manager.addView(view, layout) else if (!dragging) manager.updateViewLayout(view, layout)
        } catch (error: SecurityException) {
            android.util.Log.w("ScreenTimeOverlay", "Overlay permission or visibility rejected", error); hide()
        }
          catch (error: WindowManager.BadTokenException) {
            android.util.Log.w("ScreenTimeOverlay", "Overlay window token rejected", error); hide()
        }
    }
    private var originX = 0; private var originY = 0
    private var downX = 0f; private var downY = 0f
    private var tapping = false
    private fun handleTouch(event: android.view.MotionEvent): Boolean {
        val layout = params ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = !settings.movementLocked; tapping = true; originX = layout.x; originY = layout.y; downX = event.rawX; downY = event.rawY
            }
            MotionEvent.ACTION_MOVE -> {
                val view = label ?: return true
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (kotlin.math.abs(event.rawX - downX) >= slop || kotlin.math.abs(event.rawY - downY) >= slop) tapping = false
                if (!dragging) return true
                val (width, height) = limits(); val inset = insets()
                layout.x = (originX + event.rawX - downX).toInt().coerceIn(0, (width - inset.left - inset.right - view.width).coerceAtLeast(0))
                layout.y = (originY + event.rawY - downY).toInt().coerceIn(0, (height - inset.top - inset.bottom - view.height).coerceAtLeast(0))
                manager.updateViewLayout(view, layout)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return true
                dragging = false
                val view = label ?: return true
                val (width, height) = limits(); val inset = insets()
                moved(wide, WidgetPosition(layout.x.toFloat() / (width - inset.left - inset.right - view.width).coerceAtLeast(1),
                    layout.y.toFloat() / (height - inset.top - inset.bottom - view.height).coerceAtLeast(1)))
            }
        }
        return true
    }
    fun hide() {
        label?.let { if (it.isAttachedToWindow) manager.removeViewImmediate(it) }
        label = null; params = null; dragging = false; seeThrough = false
    }
}
