package com.dragon.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.min

/**
 * Кнопки верхней панели. На панели рисуются слева направо в порядке TOP_SLOTS
 * (MORE, MEDIA, CLIP | дракон | HISTORY, LANG, SETTINGS).
 * CALC на панели больше нет: калькулятор открывается из меню «...» (toggleCalculator()).
 */
enum class TopButton { CALC, MEDIA, CLIP, HISTORY, LANG, SETTINGS, MORE }

/** Общие ресурсы отрисовки: картинки, RGB-движок, шрифт */
class DragonTheme(context: Context) {
    val density: Float = context.resources.displayMetrics.density
    val skin = KeySkin(context)
    val glow = GlowEngine()
    var typeface: Typeface = Fonts.typeface(0)

    private var lastTick = -1000L

    init {
        glow.update(SystemClock.uptimeMillis())
    }

    /** Обновляет цвет подсветки не чаще чем раз в 8 мс */
    fun tick() {
        val now = SystemClock.uptimeMillis()
        if (now - lastTick >= 8L) {
            glow.update(now)
            lastTick = now
        }
    }
}

/** Иконка в системе координат 24x24 (пути взяты из SVG эталона) */
class Icon(val stroke: Path, val fill: Path? = null)

object Icons {
    private fun d(s: String): Path = PathParser.createPathFromPathData(s)

    private fun rr(x: Float, y: Float, w: Float, h: Float, r: Float): Path =
        Path().apply { addRoundRect(RectF(x, y, x + w, y + h), r, r, Path.Direction.CW) }

    private fun circle(cx: Float, cy: Float, r: Float): Path =
        Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }

    private fun join(vararg p: Path): Path = Path().also { out -> p.forEach { out.addPath(it) } }

    val calc: Icon by lazy {
        Icon(
            join(
                rr(4f, 2.8f, 16f, 18.4f, 3f),
                d("M7.5 6.5h9M8 11h.01M12 11h.01M16 11h.01M8 15h.01M12 15h.01M16 15h.01M8 18.5h8")
            )
        )
    }

    val media: Icon by lazy {
        Icon(join(d("M9 18V5l11-2v13"), circle(6f, 18f, 3f), circle(17f, 16f, 3f)))
    }

    val clip: Icon by lazy {
        Icon(join(rr(5f, 5f, 14f, 16f, 2f), d("M9 5V3h6v2M8 10h8M8 14h8M8 18h5")))
    }

    val history: Icon by lazy {
        Icon(join(d("M3 12a9 9 0 1 0 2.6-6.4L3 8"), d("M3 3v5h5M12 7v5l3 2")))
    }

    /**
     * Ровная шестерёнка строго по центру (12, 12): 8 симметричных зубцов,
     * считается по формуле, без сдвигов и transform.
     */
    val settings: Icon by lazy {
        val teeth = 8
        val rOut = 9.4f
        val rIn = 7.2f
        val step = (2.0 * PI / teeth).toFloat()
        val gear = Path()
        for (i in 0 until teeth) {
            val a = i * step - (PI / 2.0).toFloat()
            val pts = arrayOf(
                floatArrayOf(a - 0.30f * step, rIn),
                floatArrayOf(a - 0.15f * step, rOut),
                floatArrayOf(a + 0.15f * step, rOut),
                floatArrayOf(a + 0.30f * step, rIn)
            )
            pts.forEachIndexed { k, pt ->
                val x = 12f + pt[1] * cos(pt[0])
                val y = 12f + pt[1] * sin(pt[0])
                if (i == 0 && k == 0) gear.moveTo(x, y) else gear.lineTo(x, y)
            }
        }
        gear.close()
        Icon(join(circle(12f, 12f, 3f), gear))
    }

    val shift: Icon by lazy { Icon(d("M12 4l7.5 8.5H15V18H9v-5.5H4.5z")) }

    val caps: Icon by lazy {
        Icon(
            stroke = join(d("M12 3.5l7.5 8.5H15v4.5H9V12H4.5z"), d("M9 20.5h6")),
            fill = d("M12 3.5l7.5 8.5H15v4.5H9V12H4.5z")
        )
    }

    val backspace: Icon by lazy {
        Icon(join(d("M9 5h11a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H9l-6-7z"), d("M12.5 9.5l5 5m0-5l-5 5")))
    }

    val emoji: Icon by lazy {
        Icon(join(circle(12f, 12f, 9f), d("M8 14.2s1.4 2 4 2 4-2 4-2"), d("M9 9.6h.01M15 9.6h.01")))
    }

    val mic: Icon by lazy {
        Icon(join(rr(9f, 3f, 6f, 11f, 3f), d("M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21")))
    }

    /** Кнопка «...» (Ещё): три точки */
    val more: Icon by lazy {
        val dots = join(circle(5f, 12f, 1.8f), circle(12f, 12f, 1.8f), circle(19f, 12f, 1.8f))
        Icon(stroke = dots, fill = dots)
    }

    val enter: Icon by lazy {
        Icon(join(d("M20 5v7a2 2 0 0 1-2 2H5"), d("M9.5 9.5L5 14l4.5 4.5")))
    }

    fun forTop(b: TopButton): Icon? = when (b) {
        TopButton.CALC -> calc
        TopButton.MEDIA -> media
        TopButton.CLIP -> clip
        TopButton.HISTORY -> history
        TopButton.SETTINGS -> settings
        TopButton.MORE -> more
        TopButton.LANG -> null
    }
}

/**
 * Главное View клавиатуры: верхняя панель с драконом + клавиши.
 * Всё рисуется на Canvas (9-slice картинки из эталона, подсветка через ColorMatrix).
 *
 * Касаниями по клавишам управляет KeyGestures (следующий файл),
 * касаниями по верхней панели - сам KeyboardView.
 */
class KeyboardView(context: Context, private val prefs: Prefs) : View(context) {

    // ------------------------------------------------------------------
    // Публичные типы
    // ------------------------------------------------------------------

    interface Listener {
        fun onCommitText(text: String)
        fun onBackspace()
        fun onEnter()
        fun onEmojiKey()
        fun onMicKey()
        fun onEquals()
        fun onClear()
        fun onTopButton(button: TopButton)
        fun onLanguageChanged(lang: Lang)
        fun onLayerChanged(layer: Layer)
        fun onKeyFeedback()
        fun onToast(message: String)
    }

    class KeyCell(val spec: KeySpec, val row: Int) {
        val rect = RectF()
        var litUntil = 0L
    }

    class Popup(val cell: KeyCell, val options: List<String>) {
        val rect = RectF()
        val optionRects: List<RectF> = List(options.size) { RectF() }
        var selected = -1
    }

    private class Ripple(val cell: KeyCell, val x: Float, val y: Float, val start: Long)

    companion object {
        private const val TOP_MARGIN = 6f
        private const val TOP_BAR_H = 46f
        private const val TOP_GAP = 2f
        private const val BAR_SIDE = 4f
        private const val PAD_H = 7f
        private const val PAD_TOP = 5f
        private const val PAD_BOTTOM = 8f
        private const val ROW_GAP = 7f
        private const val KEY_GAP = 3f
        private const val NUM_ROW_H = 28f
        private const val LIT_MS = 500L
        private const val RIPPLE_MS = 450L
        private const val TOP_HIT = 0.15f
        private const val MAX_TRAIL = 90

        /** В покое экран перерисовывается ~25 раз в секунду (цвет меняется медленно), при касаниях - на каждый кадр */
        private const val IDLE_FRAME_MS = 40L

        /** Сила повышения резкости верхней панели */
        private const val BAR_SHARPEN = 0.75f

        private val BG = 0xFF050506.toInt()

        /** Кнопки верхней панели слева направо (центры - в TOP_PCT) */
        private val TOP_SLOTS = arrayOf(
            TopButton.MORE, TopButton.MEDIA, TopButton.CLIP,
            TopButton.HISTORY, TopButton.LANG, TopButton.SETTINGS
        )

        /** Центры иконок верхней панели в долях ширины панели (6.5%, 19.8%, 32.7%, 67.5%, 80.3%, 93.6%) */
        private val TOP_PCT = floatArrayOf(0.065f, 0.198f, 0.327f, 0.675f, 0.803f, 0.936f)
    }

    // ------------------------------------------------------------------
    // Состояние
    // ------------------------------------------------------------------

    var listener: Listener? = null

    val theme = DragonTheme(context)
    private val density = theme.density

    var lang: Lang = prefs.lang
        private set
    var layer: Layer = Layer.LETTERS
        private set
    var shiftOn = false
        private set
    var capsOn = false
        private set
    var showKeys = true
        private set
    var micActive = false
        set(v) {
            field = v; invalidate()
        }

    /** Какая панель сейчас открыта (подсвечивает её кнопку сверху) */
    var activePanel: TopButton? = null
        set(v) {
            field = v; invalidate()
        }

    val isUpper: Boolean get() = shiftOn || capsOn

    val cells = ArrayList<KeyCell>()

    var pressedCell: KeyCell? = null
        set(v) {
            if (field !== v) {
                field = v; invalidate()
            }
        }

    private var pressedTop: TopButton? = null
    private var topTouch = false

    var popup: Popup? = null
        private set

    val trail = ArrayList<PointF>()

    private val ripples = ArrayList<Ripple>()
    private var bottomInset = 0
    private var lastKeysArea = 0

    private val gestures = KeyGestures(this)

    // ------------------------------------------------------------------
    // Краски (создаются один раз)
    // ------------------------------------------------------------------

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val bgLeft = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgRight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val trailPath = Path()

    // Цвета текущего кадра: ВСЕ символы и иконки красятся в цвет подсветки (синхронно с Enter и рамками)
    private var cText = Color.WHITE
    private var cAccent = Color.WHITE
    private var cIdleIcon = Color.WHITE
    private var cActive = Color.WHITE

    // Анимация: пока касаются клавиш - кадры идут без пропусков
    private var busyUntil = 0L
    private var lastInvalidate = 0L

    // Верхняя панель, заранее приведённая к точному размеру на экране и резко отфильтрованная
    private var sharpBar: Bitmap? = null
    private var sharpBarGlow: Bitmap? = null
    private val barRect = RectF()
    private val skinRect = RectF()

    init {
        textPaint.typeface = theme.typeface
        applyPrefs()
    }

    // ------------------------------------------------------------------
    // Утилиты
    // ------------------------------------------------------------------

    private fun dp(v: Float) = v * density

    private fun sp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private fun topAreaPx() = dp(TOP_MARGIN + TOP_BAR_H + TOP_GAP)

    private fun rowHeightPx(row: List<KeySpec>): Float =
        if (row.first().style == KeyStyle.NUMBER_ROW) dp(NUM_ROW_H) else dp(prefs.keyHeightDp.toFloat())

    private fun keysAreaPx(): Float {
        val rows = Layouts.rows(lang, layer, prefs.numberRow)
        var sum = dp(PAD_TOP) + dp(PAD_BOTTOM) + bottomInset
        rows.forEach { sum += rowHeightPx(it) }
        sum += dp(ROW_GAP) * (rows.size - 1)
        return sum
    }

    /** Высота области клавиш (для панелей, которые её заменяют) */
    fun keysAreaHeightPx(): Int = lastKeysArea

    fun labelOf(spec: KeySpec): String =
        if (spec.type == KeyType.CHAR && layer == Layer.LETTERS && spec.swipeable && isUpper)
            spec.base.uppercase() else spec.base

    // ------------------------------------------------------------------
    // Публичные настройки
    // ------------------------------------------------------------------

    fun applyPrefs() {
        theme.typeface = Fonts.typeface(prefs.fontIndex)
        textPaint.typeface = theme.typeface
        rebuildCells()
        requestLayout()
        invalidate()
    }

    fun setLang(l: Lang) {
        if (lang == l) return
        lang = l
        rebuildCells()
        invalidate()
    }

    fun setLayer(l: Layer) {
        if (layer == l) return
        layer = l
        rebuildCells()
        requestLayout()
        invalidate()
    }

    fun setShowKeys(v: Boolean) {
        if (showKeys == v) return
        showKeys = v
        if (!v) {
            gestures.cancel()
            pressedCell = null
            dismissPopup()
            trailClear()
        }
        requestLayout()
        invalidate()
    }

    // ------------------------------------------------------------------
    // Размеры и раскладка клавиш
    // ------------------------------------------------------------------

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val b = if (Build.VERSION.SDK_INT >= 30) {
            insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        } else {
            @Suppress("DEPRECATION")
            insets.systemWindowInsetBottom
        }
        if (b != bottomInset) {
            bottomInset = b
            requestLayout()
        }
        return insets
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var w = MeasureSpec.getSize(widthMeasureSpec)
        if (w <= 0) w = resources.displayMetrics.widthPixels
        val keys = if (showKeys) keysAreaPx() else 0f
        if (showKeys) lastKeysArea = keys.toInt()
        setMeasuredDimension(w, (topAreaPx() + keys).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = w * 0.6f
        bgLeft.shader = RadialGradient(0f, h.toFloat(), r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        bgRight.shader = RadialGradient(w.toFloat(), h.toFloat(), r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        rebuildSharpBars(w)
        rebuildCells()
    }

    // ------------------------------------------------------------------
    // Чёткая верхняя панель
    // ------------------------------------------------------------------

    private fun rebuildSharpBars(w: Int) {
        val bw = (w - 2f * dp(BAR_SIDE)).toInt()
        val bh = dp(TOP_BAR_H).toInt()
        if (bw <= 0 || bh <= 0) return
        val cur = sharpBar
        if (cur != null && cur.width == bw && cur.height == bh) return
        sharpBar = makeSharp(R.drawable.kb_u0, bw, bh)
        sharpBarGlow = makeSharp(R.drawable.kb_u1, bw, bh)
    }

    /** Картинка панели растягивается один раз до точного размера на экране и дополнительно подчёркивается */
    private fun makeSharp(resId: Int, w: Int, h: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val src = BitmapFactory.decodeResource(resources, resId, opts) ?: return null
            val scaled = Bitmap.createScaledBitmap(src, w, h, true)
            if (scaled !== src) src.recycle()
            val out = if (scaled.isMutable) scaled else scaled.copy(Bitmap.Config.ARGB_8888, true)
            sharpen(out, BAR_SHARPEN)
            out
        } catch (t: Throwable) {
            null
        }
    }

    /** Нерезкая маска (unsharp mask): пиксель + amount * (пиксель - среднее 3x3) */
    private fun sharpen(bmp: Bitmap, amount: Float) {
        val w = bmp.width
        val h = bmp.height
        val src = IntArray(w * h)
        bmp.getPixels(src, 0, w, 0, 0, w, h)
        val dst = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sr = 0
                var sg = 0
                var sb = 0
                for (dy in -1..1) {
                    val yy = (y + dy).coerceIn(0, h - 1)
                    for (dx in -1..1) {
                        val xx = (x + dx).coerceIn(0, w - 1)
                        val p = src[yy * w + xx]
                        sr += (p shr 16) and 0xFF
                        sg += (p shr 8) and 0xFF
                        sb += p and 0xFF
                    }
                }
                val c = src[y * w + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val nr = (r + (r - sr / 9f) * amount).toInt().coerceIn(0, 255)
                val ng = (g + (g - sg / 9f) * amount).toInt().coerceIn(0, 255)
                val nb = (b + (b - sb / 9f) * amount).toInt().coerceIn(0, 255)
                dst[y * w + x] = (c and 0xFF000000.toInt()) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        bmp.setPixels(dst, 0, w, 0, 0, w, h)
    }

    private fun rebuildCells() {
        cells.clear()
        val w = width.toFloat()
        if (w <= 0f) return

        val rows = Layouts.rows(lang, layer, prefs.numberRow)
        val hand = prefs.hand
        val padH = dp(PAD_H)
        val availW = (w - 2 * padH) * hand.widthFraction
        val left = if (hand == HandMode.RIGHT) w - padH - availW else padH
        val gapX = dp(KEY_GAP)
        val gapY = dp(ROW_GAP)

        var y = topAreaPx() + dp(PAD_TOP)
        rows.forEachIndexed { r, row ->
            val h = rowHeightPx(row)
            var total = 0f
            row.forEach { total += it.weight }
            val unit = (availW - gapX * (row.size - 1)) / total
            var x = left
            for (spec in row) {
                val cell = KeyCell(spec, r)
                val cw = unit * spec.weight
                cell.rect.set(x, y, x + cw, y + h)
                cells.add(cell)
                x += cw + gapX
            }
            y += h + gapY
        }
    }

    // ------------------------------------------------------------------
    // Поиск клавиш и кнопок
    // ------------------------------------------------------------------

    /** Клавиша под точкой; промежутки между клавишами считаются частью соседних */
    fun cellAt(x: Float, y: Float): KeyCell? {
        val hx = dp(KEY_GAP) / 2f
        val hy = dp(ROW_GAP) / 2f
        for (c in cells) {
            val r = c.rect
            if (x >= r.left - hx && x <= r.right + hx && y >= r.top - hy && y <= r.bottom + hy) return c
        }
        return null
    }

    private fun updateBarRect() {
        barRect.set(dp(BAR_SIDE), dp(TOP_MARGIN), width - dp(BAR_SIDE), dp(TOP_MARGIN + TOP_BAR_H))
    }

    private fun topButtonAt(x: Float, y: Float): TopButton? {
        updateBarRect()
        if (y < 0f || y > topAreaPx()) return null
        val half = barRect.width() * TOP_HIT / 2f
        TOP_SLOTS.forEachIndexed { i, b ->
            val cx = barRect.left + barRect.width() * TOP_PCT[i]
            if (abs(x - cx) <= half) return b
        }
        return null
    }

    // ------------------------------------------------------------------
    // Действия
    // ------------------------------------------------------------------

    /**
     * Нажатие клавиши (отпускание пальца без свайпа).
     * BACKSPACE здесь не обрабатывается: им управляет KeyGestures
     * (одно удаление при касании + автоповтор при удержании, чтобы не было двойного удаления).
     */
    fun activate(cell: KeyCell) {
        val l = listener ?: return
        when (cell.spec.type) {
            KeyType.CHAR -> {
                l.onKeyFeedback()
                l.onCommitText(labelOf(cell.spec))
                afterCommit()
            }
            KeyType.SHIFT -> {
                l.onKeyFeedback()
                cycleShift()
            }
            KeyType.BACKSPACE -> Unit
            KeyType.CLEAR -> {
                l.onKeyFeedback(); l.onClear()
            }
            KeyType.EQUALS -> {
                l.onKeyFeedback(); l.onEquals()
            }
            KeyType.LAYER -> {
                l.onKeyFeedback()
                setLayer(if (layer == Layer.LETTERS) Layer.SYMBOLS else Layer.LETTERS)
                l.onLayerChanged(layer)
            }
            KeyType.EMOJI -> {
                l.onKeyFeedback(); l.onEmojiKey()
            }
            KeyType.MIC -> l.onMicKey()
            KeyType.SPACE -> {
                l.onKeyFeedback(); l.onCommitText(" ")
            }
            KeyType.ENTER -> {
                l.onKeyFeedback(); l.onEnter()
            }
        }
    }

    /** Shift: выкл -> один раз -> CapsLock -> выкл (как в эталоне) */
    private fun cycleShift() {
        if (shiftOn && !capsOn) {
            capsOn = true
        } else if (capsOn) {
            capsOn = false
            shiftOn = false
        } else {
            shiftOn = true
        }
        invalidate()
    }

    /** После ввода символа одиночный Shift сбрасывается */
    fun afterCommit() {
        if (shiftOn && !capsOn) {
            shiftOn = false
            invalidate()
        }
    }

    /** Калькулятор из меню «...»: включает / выключает слой калькулятора */
    fun toggleCalculator() {
        setLayer(if (layer == Layer.CALC) Layer.LETTERS else Layer.CALC)
        listener?.onLayerChanged(layer)
    }

    private fun onTopButtonTap(b: TopButton) {
        val l = listener ?: return
        l.onKeyFeedback()
        when (b) {
            TopButton.LANG -> {
                setLang(lang.next())
                setLayer(Layer.LETTERS)
                l.onLanguageChanged(lang)
                l.onLayerChanged(layer)
            }
            TopButton.CALC -> {
                setLayer(if (layer == Layer.CALC) Layer.LETTERS else Layer.CALC)
                l.onLayerChanged(layer)
                l.onTopButton(b)
            }
            else -> l.onTopButton(b)
        }
    }

    // ------------------------------------------------------------------
    // Эффекты: волна, вспышка, след свайпа
    // ------------------------------------------------------------------

    /** Вспышка и волна при нажатии (включается настройкой FX) */
    fun pressFx(cell: KeyCell, x: Float, y: Float) {
        if (!prefs.fx) return
        val now = SystemClock.uptimeMillis()
        cell.litUntil = now + LIT_MS
        busyUntil = now + LIT_MS
        ripples.add(Ripple(cell, x, y, now))
        invalidate()
    }

    /** Подсветка клавиши, над которой проходит свайп */
    fun flash(cell: KeyCell) {
        val now = SystemClock.uptimeMillis()
        cell.litUntil = now + LIT_MS
        busyUntil = now + LIT_MS
        invalidate()
    }

    fun trailAdd(x: Float, y: Float) {
        trail.add(PointF(x, y))
        if (trail.size > MAX_TRAIL) trail.removeAt(0)
        invalidate()
    }

    fun trailClear() {
        if (trail.isNotEmpty()) {
            trail.clear()
            invalidate()
        }
    }

    // ------------------------------------------------------------------
    // Всплывающее окно казахских букв (долгое нажатие)
    // ------------------------------------------------------------------

    fun showPopup(cell: KeyCell): Boolean {
        val alts = cell.spec.alts
        if (alts.isEmpty() || width <= 0) return false
        val opts = alts.map { if (isUpper) it.uppercase() else it }
        val p = Popup(cell, opts)

        val pad = dp(6f)
        val bw = dp(34f)
        val bh = dp(38f)
        val gap = dp(5f)
        val w = pad * 2 + bw * opts.size + gap * (opts.size - 1)
        val h = pad * 2 + bh

        val maxLeft = max(dp(2f), width - w - dp(2f))
        val left = (cell.rect.centerX() - w / 2f).coerceIn(dp(2f), maxLeft)
        val top = max(cell.rect.top - h - dp(8f), dp(2f))
        p.rect.set(left, top, left + w, top + h)
        opts.indices.forEach { i ->
            val x = left + pad + i * (bw + gap)
            p.optionRects[i].set(x, top + pad, x + bw, top + pad + bh)
        }
        popup = p
        invalidate()
        return true
    }

    /**
     * Какой вариант выбран пальцем (slide-to-select).
     * Выбор работает, когда палец ушёл выше клавиши или в сторону от неё.
     * Возвращает -1, если выбора нет.
     */
    fun popupIndexAt(x: Float, y: Float): Int {
        val p = popup ?: return -1
        val slack = dp(10f)
        if (x < p.rect.left - slack || x > p.rect.right + slack) return -1
        val r = p.cell.rect
        val aboveKey = y < r.top
        val sideways = x < r.left || x > r.right
        if (!aboveKey && !sideways) return -1
        var best = -1
        var bestDist = Float.MAX_VALUE
        p.optionRects.forEachIndexed { i, rr ->
            val dist = abs(x - rr.centerX())
            if (dist < bestDist) {
                bestDist = dist
                best = i
            }
        }
        return best
    }

    fun popupSelect(index: Int) {
        val p = popup ?: return
        if (p.selected != index) {
            p.selected = index
            invalidate()
        }
    }

    fun commitPopupOption(index: Int) {
        val p = popup ?: return
        if (index in p.options.indices) {
            listener?.onKeyFeedback()
            listener?.onCommitText(p.options[index])
            afterCommit()
        }
        dismissPopup()
    }

    fun dismissPopup() {
        if (popup != null) {
            popup = null
            invalidate()
        }
    }

    // ------------------------------------------------------------------
    // Касания
    // ------------------------------------------------------------------

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            topTouch = popup == null && (!showKeys || e.y < topAreaPx())
        }
        return if (topTouch) handleTopTouch(e) else gestures.onTouch(e)
    }

    private fun handleTopTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedTop = topButtonAt(e.x, e.y)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressedTop != null && topButtonAt(e.x, e.y) != pressedTop) {
                    pressedTop = null
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val b = pressedTop
                pressedTop = null
                invalidate()
                if (b != null && topButtonAt(e.x, e.y) == b) onTopButtonTap(b)
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedTop = null
                invalidate()
            }
        }
        return true
    }

    // ------------------------------------------------------------------
    // Цикл анимации
    // ------------------------------------------------------------------

    private var running = false

    private val frame = object : Runnable {
        override fun run() {
            if (isAttachedToWindow && visibility == VISIBLE && windowVisibility == VISIBLE) {
                val now = SystemClock.uptimeMillis()
                val busy = now < busyUntil || pressedCell != null || popup != null ||
                    trail.isNotEmpty() || ripples.isNotEmpty() || micActive
                if (busy || now - lastInvalidate >= IDLE_FRAME_MS) {
                    lastInvalidate = now
                    invalidate()
                }
                postOnAnimation(this)
            } else {
                running = false
            }
        }
    }

    private fun startLoop() {
        if (!running) {
            running = true
            postOnAnimation(frame)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startLoop()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startLoop()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) startLoop()
    }

    override fun onDetachedFromWindow() {
        running = false
        removeCallbacks(frame)
        gestures.cancel()
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------
    // Отрисовка
    // ------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        theme.tick()
        val g = theme.glow
        val now = SystemClock.uptimeMillis()

        val gc = g.color
        cText = ColorUtils.blendARGB(gc, Color.WHITE, 0.12f)
        cIdleIcon = cText
        cAccent = ColorUtils.blendARGB(gc, Color.WHITE, 0.28f)
        cActive = ColorUtils.blendARGB(gc, Color.WHITE, 0.62f)

        drawBackground(c, g)
        drawTopBar(c, g)

        if (showKeys) {
            for (cell in cells) drawCell(c, cell, now)
            drawRipples(c, g, now)
            drawTrail(c, g)
        }
        drawPopup(c, g)
    }

    private fun drawBackground(c: Canvas, g: GlowEngine) {
        c.drawColor(BG)
        val f = PorterDuffColorFilter(g.color, PorterDuff.Mode.SRC_IN)
        val a = (0.16f * g.intensity * 255f).toInt()
        bgLeft.colorFilter = f
        bgLeft.alpha = a
        bgRight.colorFilter = f
        bgRight.alpha = a
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgLeft)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgRight)
    }

    private fun drawTopBar(c: Canvas, g: GlowEngine) {
        updateBarRect()
        val sb = sharpBar
        val sg = sharpBarGlow
        if (sb != null && sg != null) {
            // Целые пиксели: картинка не пересэмплируется и остаётся чёткой
            val bx = barRect.left.toInt().toFloat()
            val by = barRect.top.toInt().toFloat()
            c.drawBitmap(sb, bx, by, basePaint)
            glowPaint.colorFilter = g.filter
            glowPaint.alpha = g.glowAlpha
            c.drawBitmap(sg, bx, by, glowPaint)
        } else {
            theme.skin.barBase.drawStretched(c, barRect, basePaint)
            glowPaint.colorFilter = g.filter
            glowPaint.alpha = g.glowAlpha
            theme.skin.barGlow.drawStretched(c, barRect, glowPaint)
        }

        TOP_SLOTS.forEachIndexed { i, b ->
            val cx = barRect.left + barRect.width() * TOP_PCT[i]
            val cy = barRect.centerY()
            val active = (b == TopButton.CALC && layer == Layer.CALC) || b == activePanel
            val color = when {
                b == pressedTop -> Color.WHITE
                active -> cActive
                else -> cIdleIcon
            }
            if (b == TopButton.LANG) {
                textPaint.letterSpacing = 0.025f
                drawText(c, lang.shortName, cx, cy, sp(12f), color)
                textPaint.letterSpacing = 0f
            } else {
                Icons.forTop(b)?.let { drawIcon(c, it, cx, cy, dp(25f), color) }
            }
        }
    }

    private fun drawCell(c: Canvas, cell: KeyCell, now: Long) {
        val spec = cell.spec
        val g = theme.glow
        val skin = theme.skin
        val pressed = cell === pressedCell
        val litLeft = (cell.litUntil - now).coerceAtLeast(0L)
        val lf = litLeft / LIT_MS.toFloat()
        val active = (spec.type == KeyType.SHIFT && (shiftOn || capsOn)) ||
            (spec.type == KeyType.MIC && micActive)

        val base: NineSlice
        val glowSkin: NineSlice
        when (spec.style) {
            KeyStyle.ACCENT -> {
                base = skin.accBase; glowSkin = skin.accGlow
            }
            KeyStyle.SPACE -> {
                base = skin.spaceBase; glowSkin = skin.spaceGlow
            }
            else -> {
                base = skin.keyBase; glowSkin = skin.keyGlow
            }
        }

        c.save()
        if (pressed) c.scale(0.94f, 0.94f, cell.rect.centerX(), cell.rect.centerY())

        // Рамка выходит за пределы клавиши (inset: -3px -2px в эталоне)
        skinRect.set(cell.rect)
        skinRect.inset(-dp(2f), -dp(3f))

        val isNum = spec.style == KeyStyle.NUMBER_ROW
        val isSpace = spec.style == KeyStyle.SPACE
        val hB = when {
            isSpace -> min(dp(26f), cell.rect.width() * 0.2f)
            isNum -> KeySkin.borderFor(cell.rect.width(), density) * 0.65f
            else -> KeySkin.borderFor(cell.rect.width(), density)
        }
        val vB = if (isNum) min(dp(9f), skinRect.height() * 0.3f) else min(dp(12f), skinRect.height() * 0.32f)

        base.draw(c, skinRect, hB, vB, hB, vB, basePaint)

        val ga = when {
            pressed || litLeft > 0L || active -> 255
            spec.style == KeyStyle.ACCENT -> ((0.5f + 0.5f * g.intensity) * 255f).toInt()
            else -> g.glowAlpha
        }
        glowPaint.colorFilter = g.filter
        glowPaint.alpha = ga
        glowSkin.draw(c, skinRect, hB, vB, hB, vB, glowPaint)

        // ---- содержимое ----
        // Без setShadowLayer (он дорогой на каждой клавише в каждом кадре): подсветка нажатия = цвет к белому
        var color = when {
            active -> cActive
            spec.style == KeyStyle.ACCENT -> cAccent
            else -> cText
        }
        if (litLeft > 0L) color = ColorUtils.blendARGB(color, Color.WHITE, lf)

        val cx = cell.rect.centerX()
        val cy = cell.rect.centerY()
        when (spec.type) {
            KeyType.SHIFT -> drawIcon(c, if (capsOn) Icons.caps else Icons.shift, cx, cy, dp(22f), color)
            KeyType.BACKSPACE -> drawIcon(c, Icons.backspace, cx, cy, dp(22f), color)
            KeyType.EMOJI -> drawIcon(c, Icons.emoji, cx, cy, dp(22f), color)
            KeyType.MIC -> drawIcon(c, Icons.mic, cx, cy, dp(22f), color)
            KeyType.ENTER -> drawIcon(c, Icons.enter, cx, cy, dp(22f), color)
            KeyType.SPACE -> drawSpaceContent(c, cx, cy)
            else -> drawText(c, labelOf(spec), cx, cy, textSizeFor(spec), color)
        }

        c.restore()
    }

    private fun textSizeFor(spec: KeySpec): Float = when (spec.style) {
        KeyStyle.NUMBER_ROW -> sp(12f)
        KeyStyle.SMALL -> sp(14f)
        else -> sp(18f)
    }

    /** Пробел: только название языка (Қазақша / Русский / English), цвет как у всей подсветки */
    private fun drawSpaceContent(c: Canvas, cx: Float, cy: Float) {
        drawText(c, lang.fullName, cx, cy, sp(13f), cText)
    }

    private fun drawText(c: Canvas, s: String, cx: Float, cy: Float, sizePx: Float, color: Int) {
        textPaint.textSize = sizePx
        textPaint.color = color
        val fm = textPaint.fontMetrics
        c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawIcon(c: Canvas, icon: Icon, cx: Float, cy: Float, size: Float, color: Int) {
        val s = size / 24f
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        c.scale(s, s)
        icon.fill?.let {
            iconPaint.style = Paint.Style.FILL
            iconPaint.color = color
            c.drawPath(it, iconPaint)
        }
        iconPaint.style = Paint.Style.STROKE
        iconPaint.strokeWidth = 2f
        iconPaint.color = color
        c.drawPath(icon.stroke, iconPaint)
        c.restore()
    }

    private fun drawRipples(c: Canvas, g: GlowEngine, now: Long) {
        if (ripples.isEmpty()) return
        val it = ripples.iterator()
        while (it.hasNext()) {
            val r = it.next()
            val t = (now - r.start) / RIPPLE_MS.toFloat()
            if (t >= 1f) {
                it.remove()
                continue
            }
            skinRect.set(r.cell.rect)
            skinRect.inset(-dp(2f), -dp(3f))
            c.save()
            c.clipRect(skinRect)
            val radius = dp(6f) + t * dp(66f)
            val alpha = ((1f - t) * 0.55f * 255f).toInt()
            boxPaint.style = Paint.Style.FILL
            boxPaint.color = ColorUtils.setAlphaComponent(g.color, alpha)
            c.drawCircle(r.x, r.y, radius, boxPaint)
            boxPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (alpha * 0.6f).toInt())
            c.drawCircle(r.x, r.y, radius * 0.3f, boxPaint)
            c.restore()
        }
    }

    /** Неоновый след свайпа: несколько слоёв разной ширины вместо shadowLayer (он не работает в HW) */
    private fun drawTrail(c: Canvas, g: GlowEngine) {
        if (trail.size < 2) return
        trailPath.reset()
        trail.forEachIndexed { i, p ->
            if (i == 0) trailPath.moveTo(p.x, p.y) else trailPath.lineTo(p.x, p.y)
        }
        trailPaint.strokeWidth = dp(14f)
        trailPaint.color = ColorUtils.setAlphaComponent(g.color, 40)
        c.drawPath(trailPath, trailPaint)
        trailPaint.strokeWidth = dp(8f)
        trailPaint.color = ColorUtils.setAlphaComponent(g.color, 90)
        c.drawPath(trailPath, trailPaint)
        trailPaint.strokeWidth = dp(4f)
        trailPaint.color = g.color
        c.drawPath(trailPath, trailPaint)
        trailPaint.strokeWidth = dp(1.5f)
        trailPaint.color = 0xDDFFFFFF.toInt()
        c.drawPath(trailPath, trailPaint)
    }

    private fun drawPopup(c: Canvas, g: GlowEngine) {
        val p = popup ?: return
        boxPaint.style = Paint.Style.FILL
        boxPaint.color = 0xF2050506.toInt()
        c.drawRoundRect(p.rect, dp(8f), dp(8f), boxPaint)
        boxPaint.style = Paint.Style.STROKE
        boxPaint.strokeWidth = dp(1f)
        boxPaint.color = g.color
        c.drawRoundRect(p.rect, dp(8f), dp(8f), boxPaint)

        p.options.forEachIndexed { i, s ->
            val r = p.optionRects[i]
            val sel = i == p.selected
            boxPaint.style = Paint.Style.FILL
            boxPaint.color = if (sel) ColorUtils.setAlphaComponent(g.color, 90) else 0xFF14151A.toInt()
            c.drawRoundRect(r, dp(6f), dp(6f), boxPaint)
            boxPaint.style = Paint.Style.STROKE
            boxPaint.strokeWidth = dp(1f)
            boxPaint.color = if (sel) g.color else 0x33FFFFFF
            c.drawRoundRect(r, dp(6f), dp(6f), boxPaint)
            drawText(c, s, r.centerX(), r.centerY(), sp(18f), if (sel) g.color else cAccent)
        }
    }
}
