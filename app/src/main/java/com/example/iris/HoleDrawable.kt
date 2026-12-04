package com.example.iris

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build

/** Draws [inner] with a rounded hole cut out (the tab bar under the pressed glass capsule). */
class HoleDrawable(private val inner: Drawable) : Drawable() {
    private val path = Path()
    private val rect = RectF()
    private var hole = false
    private var strength = 1f

    /** [strength]: how much of the frost is cut away inside the hole (fades in with the press). */
    fun setHole(r: RectF?, radius: Float, strength: Float = 1f) {
        if (r == null) {
            if (!hole) return
            hole = false
        } else {
            hole = true
            this.strength = strength
            rect.set(r)
            path.reset()
            path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        }
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        inner.bounds = bounds
    }

    override fun draw(canvas: Canvas) {
        if (hole && Build.VERSION.SDK_INT >= 26) {
            val save = canvas.save()
            canvas.clipOutPath(path)
            inner.draw(canvas)
            canvas.restoreToCount(save)
            if (strength < 0.995f) {
                val save2 = canvas.save()
                canvas.clipPath(path)
                val a = inner.alpha
                inner.alpha = (a * (1f - strength)).toInt()
                inner.draw(canvas)
                inner.alpha = a
                canvas.restoreToCount(save2)
            }
        } else {
            inner.draw(canvas)
        }
    }

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        inner.colorFilter = colorFilter
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
