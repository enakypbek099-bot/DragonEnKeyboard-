package com.dragon.keyboard

import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * Движок RGB-подсветки.
 *
 * В отличие от HTML-эталона:
 *  - цвет меняется непрерывно по кругу
 *    красный -> жёлтый -> синий -> зелёный -> фиолетовый -> красный;
 *  - яркость НЕ падает в темноту: "дыхание" только в пределах 75%..100%;
 *  - полный цикл цветов ~22 секунды.
 *
 * Использование: на каждом кадре вызывать update(SystemClock.uptimeMillis()),
 * затем брать color / intensity / glowAlpha / filter.
 */
class GlowEngine {

    companion object {
        /** Полный круг цветов, мс */
        const val CYCLE_MS = 22_000L

        /** Период "дыхания" яркости, мс */
        const val BREATH_MS = 5_500L

        /** Нижняя граница яркости (никогда не темнее) */
        const val MIN_INTENSITY = 0.75f

        private val PALETTE = intArrayOf(
            0xFFFF2A2A.toInt(), // красный
            0xFFFFC81E.toInt(), // жёлтый
            0xFF2F86FF.toInt(), // синий
            0xFF22E46C.toInt(), // зелёный
            0xFFB45CFF.toInt()  // фиолетовый
        )

        // Веса каналов исходной (красной) картинки при перекраске.
        // Красная подсветка несёт яркость в основном в R-канале.
        private const val WR = 0.70f
        private const val WG = 0.25f
        private const val WB = 0.05f

        /** Усиление, чтобы перекрашенный слой не выглядел тусклее оригинала */
        private const val GAIN = 1.30f
    }

    /** Текущий цвет подсветки (непрозрачный ARGB) */
    var color: Int = PALETTE[0]
        private set

    /** Текущая яркость 0.75..1.0 */
    var intensity: Float = 1f
        private set

    /** intensity в виде 0..255 для Paint.alpha светящихся слоёв */
    var glowAlpha: Int = 255
        private set

    /** Фильтр перекраски светящегося слоя в текущий цвет (один на кадр) */
    var filter: ColorFilter = ColorMatrixColorFilter(ColorMatrix())
        private set

    private val hsvA = FloatArray(3)
    private val hsvB = FloatArray(3)
    private val hsvOut = FloatArray(3)
    private val array = FloatArray(20)

    fun update(nowMs: Long) {
        // ---- цвет: плавный переход между соседними цветами палитры ----
        val n = PALETTE.size
        val pos = (nowMs % CYCLE_MS).toFloat() / CYCLE_MS * n
        val i = floor(pos).toInt() % n
        val j = (i + 1) % n
        val f = pos - floor(pos)
        // smoothstep: цвет чуть "задерживается" на чистых оттенках, без рывков
        val s = f * f * (3f - 2f * f)
        color = mixHsv(PALETTE[i], PALETTE[j], s)

        // ---- яркость: дыхание 75%..100%, в темноту не уходит ----
        val wave = 0.5f + 0.5f * sin((2.0 * PI * (nowMs % BREATH_MS) / BREATH_MS).toFloat())
        intensity = MIN_INTENSITY + (1f - MIN_INTENSITY) * wave
        glowAlpha = (intensity * 255f).toInt().coerceIn(0, 255)

        // ---- фильтр перекраски ----
        buildFilter(color)
    }

    /** Цвет с заданной прозрачностью (для теней и свечения вокруг панели) */
    fun colorWithAlpha(alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    /** Цвет, смешанный с тёмным фоном: нужен для неактивных иконок/текста */
    fun colorMixedWith(base: Int, amountOfGlow: Float): Int {
        val t = amountOfGlow.coerceIn(0f, 1f)
        val r = (Color.red(base) + (Color.red(color) - Color.red(base)) * t).toInt()
        val g = (Color.green(base) + (Color.green(color) - Color.green(base)) * t).toInt()
        val b = (Color.blue(base) + (Color.blue(color) - Color.blue(base)) * t).toInt()
        return Color.rgb(r, g, b)
    }

    // ---------------------------------------------------------------

    /** Интерполяция в HSV по кратчайшему пути оттенка (без серых "грязных" середин) */
    private fun mixHsv(c1: Int, c2: Int, t: Float): Int {
        Color.colorToHSV(c1, hsvA)
        Color.colorToHSV(c2, hsvB)

        var dh = hsvB[0] - hsvA[0]
        if (dh > 180f) dh -= 360f
        if (dh < -180f) dh += 360f

        var h = hsvA[0] + dh * t
        if (h < 0f) h += 360f
        if (h >= 360f) h -= 360f

        hsvOut[0] = h
        hsvOut[1] = hsvA[1] + (hsvB[1] - hsvA[1]) * t
        hsvOut[2] = hsvA[2] + (hsvB[2] - hsvA[2]) * t
        return Color.HSVToColor(hsvOut)
    }

    /**
     * Матрица "светящийся слой -> цвет подсветки".
     * Яркость пикселя берётся из исходной картинки, цвет подставляется целевой,
     * альфа-канал не меняется (форма свечения сохраняется).
     */
    private fun buildFilter(c: Int) {
        val cr = Color.red(c) / 255f
        val cg = Color.green(c) / 255f
        val cb = Color.blue(c) / 255f

        array[0] = WR * cr * GAIN; array[1] = WG * cr * GAIN; array[2] = WB * cr * GAIN; array[3] = 0f; array[4] = 0f
        array[5] = WR * cg * GAIN; array[6] = WG * cg * GAIN; array[7] = WB * cg * GAIN; array[8] = 0f; array[9] = 0f
        array[10] = WR * cb * GAIN; array[11] = WG * cb * GAIN; array[12] = WB * cb * GAIN; array[13] = 0f; array[14] = 0f
        array[15] = 0f; array[16] = 0f; array[17] = 0f; array[18] = 1f; array[19] = 0f

        filter = ColorMatrixColorFilter(ColorMatrix(array))
    }
}
