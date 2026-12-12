package com.dragon.keyboard

import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * Движок RGB-подсветки.
 *
 *  - цвет меняется непрерывно по кругу
 *    красный -> жёлтый -> синий -> зелёный -> фиолетовый -> красный (~22 секунды);
 *  - яркость НЕ падает в темноту: "дыхание" только в пределах 75%..100%;
 *  - ВСЕ производные цвета и фильтры (текст, иконки, ореол, белая сердцевина, фон)
 *    считаются здесь, один раз за тик, и берутся из одного цвета: клавиши, буквы,
 *    дракон и панели всегда меняют цвет синхронно.
 *
 * Для onDraw: ничего не создаётся каждый кадр. Фильтры пересобираются только когда цвет
 * сдвинулся заметно (шаг квантования 4 из 255 по каждому каналу, глазом не виден).
 *
 * Неоновая подсветка рисуется двумя проходами одной и той же светящейся картинки:
 *   1) ореол:     paint.colorFilter = glow.filter;     paint.alpha = glow.glowAlpha
 *   2) сердцевина: paint.colorFilter = glow.coreFilter; paint.alpha = glow.coreAlpha;
 *                  paint.xfermode = glow.addMode      (PorterDuff.Mode.ADD, не затемняет фон)
 * Старый код, который использует только filter + glowAlpha, продолжает работать.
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

        /** Усиление ореола (было 1.30): перекрашенный слой ярче оригинала, сочнее и насыщеннее */
        private const val GAIN = 1.55f

        /** Сердцевина: насколько цвет смешан с белым (0 = цвет, 1 = чисто белый) */
        private const val CORE_WHITE = 0.62f

        /** Сердцевина: крутизна и порог, чтобы белым становились только самые яркие пиксели свечения */
        private const val CORE_GAIN = 2.6f
        private const val CORE_THRESHOLD = 1.05f

        /** Шаг квантования цвета для пересборки фильтров */
        private const val QUANT_MASK = 0xFCFCFC
    }

    /** Текущий цвет подсветки (непрозрачный ARGB) */
    var color: Int = PALETTE[0]
        private set

    /** Текущая яркость 0.75..1.0 */
    var intensity: Float = 1f
        private set

    /** intensity в виде 0..255 для Paint.alpha светящихся слоёв (ореол) */
    var glowAlpha: Int = 255
        private set

    /** Альфа белой сердцевины (проход ADD), 0..255 */
    var coreAlpha: Int = 255
        private set

    /** Альфа мягкого блика (ADD-слой вокруг клавиш и панели), 0..255 */
    var bloomAlpha: Int = 160
        private set

    /** Фильтр перекраски светящегося слоя в яркий цветной ореол */
    var filter: ColorFilter = ColorMatrixColorFilter(ColorMatrix())
        private set

    /** Фильтр "светящийся слой -> белая сердцевина цвета подсветки"; использовать ТОЛЬКО с addMode */
    var coreFilter: ColorFilter = ColorMatrixColorFilter(ColorMatrix())
        private set

    /** Заливка цветом подсветки с сохранением формы (SRC_IN): фон, блики, контуры */
    var tintFilter: ColorFilter = PorterDuffColorFilter(PALETTE[0], PorterDuff.Mode.SRC_IN)
        private set

    /** Аддитивное наложение: свет складывается с фоном и никогда не затемняет */
    val addMode: PorterDuffXfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)

    // ---- цвета для текста, иконок, граней (готовы на каждый тик) ----

    /** Обычный текст и иконки */
    var textColor: Int = Color.WHITE
        private set

    /** Enter, "=", акценты */
    var accentColor: Int = Color.WHITE
        private set

    /** Активная кнопка (Shift, микрофон, открытая панель) */
    var activeColor: Int = Color.WHITE
        private set

    /** Почти белый с оттенком цвета: сердцевина, блик по краю фаски */
    var hotColor: Int = Color.WHITE
        private set

    private val hsvA = FloatArray(3)
    private val hsvB = FloatArray(3)
    private val hsvOut = FloatArray(3)
    private val array = FloatArray(20)
    private val matrix = ColorMatrix()

    private var lastKey = -1

    init {
        update(0L)
    }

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
        coreAlpha = ((0.70f + 0.30f * intensity) * 255f).toInt().coerceIn(0, 255)
        bloomAlpha = ((0.45f + 0.35f * intensity) * 255f).toInt().coerceIn(0, 255)

        // ---- фильтры и производные цвета: только если цвет сдвинулся заметно ----
        val key = color and QUANT_MASK
        if (key != lastKey) {
            lastKey = key
            rebuild(color)
        }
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

    private fun rebuild(c: Int) {
        // цвета текста и иконок (раньше считались в onDraw каждый кадр)
        textColor = ColorUtils.blendARGB(c, Color.WHITE, 0.12f)
        accentColor = ColorUtils.blendARGB(c, Color.WHITE, 0.28f)
        activeColor = ColorUtils.blendARGB(c, Color.WHITE, 0.62f)
        hotColor = ColorUtils.blendARGB(c, Color.WHITE, CORE_WHITE)

        tintFilter = PorterDuffColorFilter(c, PorterDuff.Mode.SRC_IN)
        buildHaloFilter(c)
        buildCoreFilter(hotColor)
    }

    /**
     * Матрица "светящийся слой -> цвет подсветки".
     * Яркость пикселя берётся из исходной картинки, цвет подставляется целевой,
     * альфа-канал не меняется (форма свечения сохраняется).
     */
    private fun buildHaloFilter(c: Int) {
        val cr = Color.red(c) / 255f
        val cg = Color.green(c) / 255f
        val cb = Color.blue(c) / 255f

        array.fill(0f)
        array[0] = WR * cr * GAIN; array[1] = WG * cr * GAIN; array[2] = WB * cr * GAIN
        array[5] = WR * cg * GAIN; array[6] = WG * cg * GAIN; array[7] = WB * cg * GAIN
        array[10] = WR * cb * GAIN; array[11] = WG * cb * GAIN; array[12] = WB * cb * GAIN
        array[18] = 1f

        matrix.set(array)
        filter = ColorMatrixColorFilter(matrix)
    }

    /**
     * Сердцевина: из яркости свечения берётся только верхушка (крутая кривая с порогом),
     * окрашенная почти в белый. Всё, что тусклее порога, уходит в чёрный, а при наложении
     * ADD чёрный ничего не меняет, поэтому остаётся тонкая белая "жила" неона по краю.
     */
    private fun buildCoreFilter(core: Int) {
        val cr = Color.red(core) / 255f
        val cg = Color.green(core) / 255f
        val cb = Color.blue(core) / 255f

        array.fill(0f)
        array[0] = WR * cr * CORE_GAIN; array[1] = WG * cr * CORE_GAIN; array[2] = WB * cr * CORE_GAIN
        array[4] = -255f * cr * CORE_THRESHOLD
        array[5] = WR * cg * CORE_GAIN; array[6] = WG * cg * CORE_GAIN; array[7] = WB * cg * CORE_GAIN
        array[9] = -255f * cg * CORE_THRESHOLD
        array[10] = WR * cb * CORE_GAIN; array[11] = WG * cb * CORE_GAIN; array[12] = WB * cb * CORE_GAIN
        array[14] = -255f * cb * CORE_THRESHOLD
        array[18] = 1f

        matrix.set(array)
        coreFilter = ColorMatrixColorFilter(matrix)
    }
}
