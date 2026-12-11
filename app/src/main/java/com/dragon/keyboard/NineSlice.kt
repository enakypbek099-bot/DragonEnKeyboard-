package com.dragon.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.min

/**
 * 9-slice отрисовка картинки на Canvas.
 *
 * Размеры срезов (srcL, srcT, srcR, srcB) задаются в пикселях ИСХОДНОЙ картинки
 * (аналог border-image-slice из HTML-эталона).
 * Размеры границ на экране (dstL, dstT, dstR, dstB) передаются при отрисовке в px.
 */
class NineSlice(
    private val bmp: Bitmap,
    private val srcL: Int,
    private val srcT: Int,
    private val srcR: Int,
    private val srcB: Int
) {
    private val s = Rect()
    private val d = RectF()

    /** Обычный вариант: одинаковая граница на экране со всех сторон */
    fun draw(canvas: Canvas, dst: RectF, border: Float, paint: Paint) =
        draw(canvas, dst, border, border, border, border, paint)

    fun draw(
        canvas: Canvas,
        dst: RectF,
        dstL: Float,
        dstT: Float,
        dstR: Float,
        dstB: Float,
        paint: Paint
    ) {
        val w = dst.width()
        val h = dst.height()
        if (w <= 0f || h <= 0f) return

        // Если места мало, границы сжимаются пропорционально (центр не схлопывается в минус)
        val kx = if (dstL + dstR > w) w / (dstL + dstR) else 1f
        val ky = if (dstT + dstB > h) h / (dstT + dstB) else 1f
        val l = dstL * kx
        val r = dstR * kx
        val t = dstT * ky
        val b = dstB * ky

        val bw = bmp.width
        val bh = bmp.height

        val xs = intArrayOf(0, srcL, bw - srcR, bw)
        val ys = intArrayOf(0, srcT, bh - srcB, bh)
        val xd = floatArrayOf(dst.left, dst.left + l, dst.right - r, dst.right)
        val yd = floatArrayOf(dst.top, dst.top + t, dst.bottom - b, dst.bottom)

        for (row in 0 until 3) {
            for (col in 0 until 3) {
                val sw = xs[col + 1] - xs[col]
                val sh = ys[row + 1] - ys[row]
                if (sw <= 0 || sh <= 0) continue
                if (xd[col + 1] <= xd[col] || yd[row + 1] <= yd[row]) continue
                s.set(xs[col], ys[row], xs[col + 1], ys[row + 1])
                d.set(xd[col], yd[row], xd[col + 1], yd[row + 1])
                canvas.drawBitmap(bmp, s, d, paint)
            }
        }
    }

    /** Простое растягивание на весь прямоугольник (верхняя панель с драконом) */
    fun drawStretched(canvas: Canvas, dst: RectF, paint: Paint) {
        s.set(0, 0, bmp.width, bmp.height)
        canvas.drawBitmap(bmp, s, dst, paint)
    }
}

/**
 * Все 8 картинок из эталона (kb_u0..kb_u7), загружаются один раз.
 *
 *  u0/u1 - верхняя панель дракона (погашенная / светящаяся)
 *  u2/u3 - обычная клавиша
 *  u4/u5 - акцентная клавиша (Enter, =)
 *  u6/u7 - пробел с короной и названием языка
 */
class KeySkin(context: Context) {

    private fun load(id: Int): Bitmap {
        val o = BitmapFactory.Options().apply { inScaled = false }
        return BitmapFactory.decodeResource(context.resources, id, o)
    }

    private val context = context.applicationContext

    private val b0 = load(R.drawable.kb_u0)
    private val b1 = load(R.drawable.kb_u1)
    private val b2 = load(R.drawable.kb_u2)
    private val b3 = load(R.drawable.kb_u3)
    private val b4 = load(R.drawable.kb_u4)
    private val b5 = load(R.drawable.kb_u5)
    private val b6 = load(R.drawable.kb_u6)
    private val b7 = load(R.drawable.kb_u7)

    // Верхняя панель: растягивается целиком
    val barBase = NineSlice(b0, 0, 0, 0, 0)
    val barGlow = NineSlice(b1, 0, 0, 0, 0)

    // Обычная клавиша: срез 48 со всех сторон (border-image-slice: 48 fill)
    val keyBase = NineSlice(b2, 48, 48, 48, 48)
    val keyGlow = NineSlice(b3, 48, 48, 48, 48)

    // Акцентная клавиша: срез 48
    val accBase = NineSlice(b4, 48, 48, 48, 48)
    val accGlow = NineSlice(b5, 48, 48, 48, 48)

    // Пробел: сверху/снизу 48, слева/справа 130 (border-image-slice: 48 130 fill)
    val spaceBase = NineSlice(b6, 130, 48, 130, 48)
    val spaceGlow = NineSlice(b7, 130, 48, 130, 48)

    companion object {
        /**
         * Ширина границы 9-slice на экране для клавиши.
         * Пропорциональна ширине клавиши, чтобы центр не схлопывался
         * (в первом ряду 12 клавиш, ~26dp каждая на 360dp).
         */
        fun borderFor(keyWidthPx: Float, density: Float): Float =
            min(12f * density, keyWidthPx * 0.35f)
    }
}
