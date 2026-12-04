package com.example.iris

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * Slider with a liquid glass knob, matching [GlassSwitch]: touched, the knob grows and turns into
 * clear glass (rim + sheen); the filled part is green like the switches.
 */
class GlassSlider(context: Context) : View(context) {

    private val d = resources.displayMetrics.density
    private val night = Glass.isNight(context)
    private val trackH = 6f * d
    private val knob = 26f * d

    /** 0..1 */
    var value = 1f
        set(v) {
            field = v.coerceIn(0f, 1f)
            invalidate()
        }
    var onChange: ((Float) -> Unit)? = null
    var onRelease: ((Float) -> Unit)? = null

    private var press = 0f
    private var anim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * d }
    private val rect = RectF()
    private val offColor = if (night) Color.argb(70, 120, 120, 128) else Color.argb(40, 120, 120, 128)
    private val onColor = 0xFF34C759.toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (knob + 16 * d).toInt())
    }

    private fun animatePress(target: Float) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(press, target).apply {
            duration = if (target > press) 160L else 280L
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                press = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun valueAt(x: Float): Float {
        val l = knob / 2f + 4 * d
        val r = width - knob / 2f - 4 * d
        return ((x - l) / (r - l)).coerceIn(0f, 1f)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                animatePress(1f)
                value = valueAt(event.x)
                onChange?.invoke(value)
            }
            MotionEvent.ACTION_MOVE -> {
                value = valueAt(event.x)
                onChange?.invoke(value)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animatePress(0f)
                onRelease?.invoke(value)
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val l = knob / 2f + 4 * d
        val r = width - knob / 2f - 4 * d
        val cy = height / 2f
        val cx = l + (r - l) * value
        paint.color = offColor
        rect.set(l, cy - trackH / 2f, r, cy + trackH / 2f)
        canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint)
        paint.color = onColor
        rect.set(l, cy - trackH / 2f, cx, cy + trackH / 2f)
        canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint)

        val pr = press.coerceIn(0f, 1f)
        val kw = knob + 10f * d * pr
        val kh = knob + 2f * d * pr
        rect.set(cx - kw / 2f, cy - kh / 2f, cx + kw / 2f, cy + kh / 2f)
        val rr = kh / 2f
        paint.color = Color.argb((255 * (1f - 0.8f * pr)).toInt(), 255, 255, 255)
        paint.setShadowLayer(0.5f * d + 2.5f * d * (1f - pr), 0f, 1f * d, Color.argb((50 * (1f - pr)).toInt(), 0, 0, 0))
        canvas.drawRoundRect(rect, rr, rr, paint)
        paint.clearShadowLayer()
        if (pr > 0.01f) {
            paint.shader = LinearGradient(
                0f, rect.top, 0f, rect.bottom,
                Color.argb((90 * pr).toInt(), 255, 255, 255), Color.argb((10 * pr).toInt(), 255, 255, 255),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, rr, rr, paint)
            paint.shader = null
            rim.color = Color.argb((200 * pr).toInt(), 255, 255, 255)
            canvas.drawRoundRect(rect, rr, rr, rim)
        }
    }
}
