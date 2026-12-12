package com.dragon.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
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
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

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
 * Готовая графика одной клавиши. Строится ОДИН раз под размер клавиши (при смене раскладки/размера),
 * а в onDraw только рисуется готовыми картинками: никаких setShadowLayer, градиентов и Path в кадре.
 *
 *  base - векторная 3D-фаска тёмной стали/хрома (8 граней с разным светом) + тёмное стекло внутри;
 *  halo - мягкий неоновый ореол (белая маска, красится в цвет подсветки и кладётся через ADD);
 *  core - тонкая яркая сердцевина неоновой трубки (белая маска, кладётся через ADD).
 */
internal class KeyArt(val base: Bitmap, val halo: Bitmap, val core: Bitmap, val pad: Float)

/**
 * Главное View клавиатуры: верхняя панель с драконом + клавиши.
 * Верхняя панель - картинки дракона (kb_u0/kb_u1), клавиши - векторная графика, всё рисуется на Canvas.
 * Цвет подсветки у всего общий (GlowEngine), поэтому клавиши, буквы, иконки и дракон меняют цвет синхронно.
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

        /** Готовая графика клавиши (строится в rebuildCells) */
        internal var art: KeyArt? = null

        /** Заглавная подпись считается один раз, а не на каждый кадр */
        internal val upper: String = spec.base.uppercase()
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

        /** Сколько разных размеров клавиш держим в кэше графики */
        private const val ART_CACHE_MAX = 40

        private val BG = 0xFF050506.toInt()

        /** Кнопки верхней панели слева направо (центры - в TOP_PCT) */
        private val TOP_SLOTS = arrayOf(
            TopButton.MORE, TopButton.MEDIA, TopButton.CLIP,
            TopButton.HISTORY, TopButton.LANG, TopButton.SETTINGS
        )

        /** Центры иконок верхней панели в долях ширины панели (6.5%, 19.8%, 32.7%, 67.5%, 80.3%, 93.6%) */
        private val TOP_PCT = floatArrayOf(0.065f, 0.198f, 0.327f, 0.675f, 0.803f, 0.936f)

        // Нормали 8 граней восьмиугольника (грань i идёт от вершины i к вершине i+1):
        // верх, верх-право, право, низ-право, низ, низ-лево, лево, верх-лево
        private val OCT_NX = floatArrayOf(0f, 0.7071f, 1f, 0.7071f, 0f, -0.7071f, -1f, -0.7071f)
        private val OCT_NY = floatArrayOf(-1f, -0.7071f, 0f, 0.7071f, 1f, 0.7071f, 0f, -0.7071f)

        // Свет падает сверху слева
        private const val LIGHT_X = -0.45f
        private const val LIGHT_Y = -0.89f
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

    /** Текущий зазор между рядами в px (в kk он чуть меньше, чтобы общая высота не менялась) */
    private var rowGapPx = 0f

    private val gestures = KeyGestures(this)

    // ------------------------------------------------------------------
    // Краски и кэши (создаются один раз)
    // ------------------------------------------------------------------

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }

    /** Аддитивная краска: свет складывается с фоном и никогда его не затемняет */
    private val addPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
        xfermode = theme.glow.addMode
    }
    private val bgLeft = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgRight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fm = Paint.FontMetrics()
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

    /** Белая сердцевина: фильтр пересоздаётся только когда цвет сдвинулся заметно (см. GlowEngine) */
    private var hotFilter: ColorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
    private var hotKey = 0

    /** Размеры шрифтов считаются один раз */
    private val szNormal = sp(18f)
    private val szSmall = sp(14f)
    private val szNum = sp(12f)
    private val szSpace = sp(13f)
    private val szLang = sp(12f)

    /** Кэш графики клавиш: ключ = стиль + ширина + высота */
    private val artCache = HashMap<Long, KeyArt>()

    // Анимация: пока касаются клавиш - кадры идут без пропусков
    private var busyUntil = 0L
    private var lastInvalidate = 0L

    // Верхняя панель, заранее приведённая к точному размеру на экране и резко отфильтрованная
    private var sharpBar: Bitmap? = null
    private var sharpBarGlow: Bitmap? = null
    private val barRect = RectF()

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

    /** Сумма высот рядов + зазоры между ними при заданном зазоре */
    private fun stackHeightPx(rows: List<List<KeySpec>>, gapPx: Float): Float {
        var sum = 0f
        rows.forEach { sum += rowHeightPx(it) }
        return sum + gapPx * (rows.size - 1)
    }

    /** Высота стопки рядов у эталона (ru): ОДИНАКОВА для kk, ru и en */
    private fun referenceStackPx(): Float =
        stackHeightPx(Layouts.referenceRows(layer, prefs.numberRow), dp(ROW_GAP))

    private fun keysAreaPx(): Float =
        dp(PAD_TOP) + dp(PAD_BOTTOM) + bottomInset + referenceStackPx()

    /** Высота области клавиш (для панелей, которые её заменяют) */
    fun keysAreaHeightPx(): Int = lastKeysArea

    fun labelOf(spec: KeySpec): String =
        if (spec.type == KeyType.CHAR && layer == Layer.LETTERS && spec.swipeable && isUpper)
            spec.base.uppercase() else spec.base

    /** То же самое, но без создания строки на каждый кадр */
    private fun labelOf(cell: KeyCell): String =
        if (cell.spec.type == KeyType.CHAR && layer == Layer.LETTERS && cell.spec.swipeable && isUpper)
            cell.upper else cell.spec.base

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

        // Одинаковая общая высота для kk / ru / en: все ряды (и зазоры между ними) масштабируются
        // так, чтобы их сумма равнялась сумме эталона (ru). Для ru и en коэффициент равен 1.
        val ownStack = stackHeightPx(rows, dp(ROW_GAP))
        val k = if (ownStack > 0f) referenceStackPx() / ownStack else 1f
        val gapY = dp(ROW_GAP) * k
        rowGapPx = gapY

        if (artCache.size > ART_CACHE_MAX) artCache.clear()

        var y = topAreaPx() + dp(PAD_TOP)
        rows.forEachIndexed { r, row ->
            val h = rowHeightPx(row) * k
            var total = 0f
            row.forEach { total += it.weight }
            val unit = (availW - gapX * (row.size - 1)) / total
            var x = left
            for (spec in row) {
                val cell = KeyCell(spec, r)
                val cw = unit * spec.weight
                cell.rect.set(x, y, x + cw, y + h)
                attachArt(cell)
                cells.add(cell)
                x += cw + gapX
            }
            y += h + gapY
        }
    }

    // ------------------------------------------------------------------
    // Векторная графика клавиш (строится один раз и кэшируется)
    // ------------------------------------------------------------------

    private fun attachArt(cell: KeyCell) {
        val wI = cell.rect.width().roundToInt().coerceAtLeast(4)
        val hI = cell.rect.height().roundToInt().coerceAtLeast(4)
        val style = when (cell.spec.style) {
            KeyStyle.NUMBER_ROW -> KeyStyle.NUMBER_ROW
            KeyStyle.SPACE -> KeyStyle.SPACE
            else -> KeyStyle.NORMAL
        }
        val key = (style.ordinal.toLong() shl 40) or (wI.toLong() shl 20) or hI.toLong()
        var art = artCache[key]
        if (art == null) {
            art = buildArt(wI, hI, style)
            artCache[key] = art
        }
        cell.art = art
    }

    /** Вершины восьмиугольника со срезанными углами (по часовой, начиная с верха-слева) */
    private fun octagon(l: Float, t: Float, r: Float, b: Float, c: Float, out: FloatArray) {
        out[0] = l + c; out[1] = t
        out[2] = r - c; out[3] = t
        out[4] = r; out[5] = t + c
        out[6] = r; out[7] = b - c
        out[8] = r - c; out[9] = b
        out[10] = l + c; out[11] = b
        out[12] = l; out[13] = b - c
        out[14] = l; out[15] = t + c
    }

    private fun octPath(v: FloatArray): Path {
        val p = Path()
        p.moveTo(v[0], v[1])
        for (i in 1..7) p.lineTo(v[2 * i], v[2 * i + 1])
        p.close()
        return p
    }

    private fun buildArt(wPx: Int, hPx: Int, style: KeyStyle): KeyArt {
        val pad = dp(7f)
        val bw = ceil(wPx + 2f * pad).toInt()
        val bh = ceil(hPx + 2f * pad).toInt()
        val isNum = style == KeyStyle.NUMBER_ROW
        val isSpace = style == KeyStyle.SPACE

        // Видимая форма чуть шире клавиши (как рамка в эталоне)
        val l = pad - dp(1.2f)
        val t = pad - dp(2f)
        val r = pad + wPx + dp(1.2f)
        val b = pad + hPx + dp(2f)
        val sw = r - l
        val sh = b - t

        val bevel = if (isNum) min(dp(2.2f), sh * 0.14f) else min(dp(3.4f), sh * 0.13f)
        val cham = min(
            if (isSpace) dp(10f) else dp(8f),
            min(sw, sh) * (if (isNum) 0.22f else 0.27f)
        )
        // Внутренняя диагональ параллельна внешней: c' = c - bevel * (2 - sqrt(2))
        val chamIn = max(cham - bevel * 0.586f, dp(1f))

        val outer = FloatArray(16)
        val inner = FloatArray(16)
        val tube = FloatArray(16)
        val spec = FloatArray(16)
        octagon(l, t, r, b, cham, outer)
        octagon(l + bevel, t + bevel, r - bevel, b - bevel, chamIn, inner)
        val tubeIn = bevel + dp(0.9f)
        octagon(l + tubeIn, t + tubeIn, r - tubeIn, b - tubeIn, max(cham - tubeIn * 0.586f, dp(1f)), tube)
        val sp0 = dp(0.55f)
        octagon(l + sp0, t + sp0, r - sp0, b - sp0, max(cham - sp0 * 0.586f, dp(1f)), spec)

        val outerPath = octPath(outer)
        val innerPath = octPath(inner)
        val tubePath = octPath(tube)

        // ---------------- base: тёмная сталь, фаска, стекло ----------------
        val base = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(base)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Мягкая тень под клавишей (blur - один раз, при построении)
        p.style = Paint.Style.FILL
        p.color = 0xB3000000.toInt()
        p.maskFilter = BlurMaskFilter(dp(2.6f), BlurMaskFilter.Blur.NORMAL)
        c.save()
        c.translate(0f, dp(1.6f))
        c.drawPath(outerPath, p)
        c.restore()
        p.maskFilter = null

        // Подложка под грани (убирает тонкие щели между гранями)
        p.color = 0xFF30343C.toInt()
        c.drawPath(outerPath, p)

        // 8 граней фаски: яркость зависит от того, куда смотрит грань (свет сверху слева)
        val face = Path()
        for (i in 0 until 8) {
            val j = (i + 1) % 8
            face.reset()
            face.moveTo(outer[2 * i], outer[2 * i + 1])
            face.lineTo(outer[2 * j], outer[2 * j + 1])
            face.lineTo(inner[2 * j], inner[2 * j + 1])
            face.lineTo(inner[2 * i], inner[2 * i + 1])
            face.close()

            val dot = OCT_NX[i] * LIGHT_X + OCT_NY[i] * LIGHT_Y
            val tt = ((dot + 1f) / 2f).coerceIn(0f, 1f)
            val col = ColorUtils.blendARGB(0xFF15171C.toInt(), 0xFFD6DCE8.toInt(), tt * tt)
            val ox = (outer[2 * i] + outer[2 * j]) / 2f
            val oy = (outer[2 * i + 1] + outer[2 * j + 1]) / 2f
            val ix = (inner[2 * i] + inner[2 * j]) / 2f
            val iy = (inner[2 * i + 1] + inner[2 * j + 1]) / 2f
            p.shader = LinearGradient(
                ox, oy, ix, iy,
                ColorUtils.blendARGB(col, Color.WHITE, 0.22f),
                ColorUtils.blendARGB(col, Color.BLACK, 0.35f),
                Shader.TileMode.CLAMP
            )
            c.drawPath(face, p)
        }
        p.shader = null

        // Чёткий тёмный контур по внешнему краю
        p.style = Paint.Style.STROKE
        p.strokeWidth = dp(0.9f)
        p.strokeJoin = Paint.Join.MITER
        p.color = 0xE6000000.toInt()
        c.drawPath(outerPath, p)

        // Тёмное стекло внутри
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(
            0f, t + bevel, 0f, b - bevel,
            0xFF20232B.toInt(), 0xFF0B0C10.toInt(), Shader.TileMode.CLAMP
        )
        c.drawPath(innerPath, p)
        p.shader = null

        c.save()
        c.clipPath(innerPath)
        // Внутренняя тень сверху (глубина утопленной площадки)
        val shTop = t + bevel
        val shBottom = shTop + dp(7f)
        p.shader = LinearGradient(0f, shTop, 0f, shBottom, 0xA6000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        c.drawRect(l, shTop, r, shBottom, p)
        // Лёгкий отсвет снизу
        val lbTop = b - bevel - dp(6f)
        p.shader = LinearGradient(0f, lbTop, 0f, b - bevel, 0x00FFFFFF, 0x1AFFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(l, lbTop, r, b, p)
        p.shader = null
        c.restore()

        // Тёмный ободок площадки
        p.style = Paint.Style.STROKE
        p.strokeWidth = dp(0.8f)
        p.color = 0xCC000000.toInt()
        c.drawPath(innerPath, p)

        // Яркий блик по верхней кромке и верхнему левому срезу
        val specPath = Path()
        specPath.moveTo(spec[14], spec[15])
        specPath.lineTo(spec[0], spec[1])
        specPath.lineTo(spec[2], spec[3])
        specPath.lineTo(spec[4], spec[5])
        p.strokeWidth = dp(0.9f)
        p.strokeJoin = Paint.Join.ROUND
        p.strokeCap = Paint.Cap.ROUND
        p.shader = LinearGradient(
            l, 0f, r, 0f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xB8FFFFFF.toInt(), 0x33FFFFFF),
            floatArrayOf(0f, 0.4f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawPath(specPath, p)
        p.shader = null

        // ---------------- halo: мягкий неоновый ореол (белая маска) ----------------
        val halo = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val hc = Canvas(halo)
        val hp = Paint(Paint.ANTI_ALIAS_FLAG)
        hp.style = Paint.Style.STROKE
        hp.strokeJoin = Paint.Join.ROUND
        // Снизу ярче, сверху мягче (как в эталоне)
        hp.shader = LinearGradient(0f, t, 0f, b, 0x99FFFFFF.toInt(), 0xFFFFFFFF.toInt(), Shader.TileMode.CLAMP)
        hp.strokeWidth = dp(3.6f)
        hp.maskFilter = BlurMaskFilter(dp(4.4f), BlurMaskFilter.Blur.NORMAL)
        hc.drawPath(tubePath, hp)
        hp.strokeWidth = dp(2.1f)
        hp.maskFilter = BlurMaskFilter(dp(1.7f), BlurMaskFilter.Blur.NORMAL)
        hc.drawPath(tubePath, hp)
        // Лёгкая заливка свечением внутри площадки
        hp.shader = null
        hp.style = Paint.Style.FILL
        hp.color = 0x1FFFFFFF
        hp.maskFilter = BlurMaskFilter(dp(6f), BlurMaskFilter.Blur.NORMAL)
        hc.drawPath(innerPath, hp)

        // ---------------- core: яркая сердцевина трубки (белая маска) ----------------
        val core = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cc = Canvas(core)
        val cp = Paint(Paint.ANTI_ALIAS_FLAG)
        cp.style = Paint.Style.STROKE
        cp.strokeJoin = Paint.Join.ROUND
        cp.strokeWidth = dp(1.15f)
        cp.shader = LinearGradient(0f, t, 0f, b, 0xCCFFFFFF.toInt(), 0xFFFFFFFF.toInt(), Shader.TileMode.CLAMP)
        cp.maskFilter = BlurMaskFilter(dp(0.6f), BlurMaskFilter.Blur.NORMAL)
        cc.drawPath(tubePath, cp)

        return KeyArt(base, halo, core, pad)
    }

    // ------------------------------------------------------------------
    // Поиск клавиш и кнопок
    // ------------------------------------------------------------------

    /** Клавиша под точкой; промежутки между клавишами считаются частью соседних */
    fun cellAt(x: Float, y: Float): KeyCell? {
        val hx = dp(KEY_GAP) / 2f
        val hy = rowGapPx / 2f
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
            // События приходят сразу, без пакетирования по кадрам: быстрый набор не отстаёт от пальцев
            requestUnbufferedDispatch(e)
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

        // Фильтр белой сердцевины пересоздаётся только при заметной смене цвета (раз в десятки мс, не каждый кадр)
        if (g.hotColor != hotKey) {
            hotKey = g.hotColor
            hotFilter = PorterDuffColorFilter(hotKey, PorterDuff.Mode.SRC_IN)
        }

        drawBackground(c, g)
        drawTopBar(c, g)

        if (showKeys) {
            for (cell in cells) drawCell(c, cell, g, now)
            drawRipples(c, g, now)
            drawTrail(c, g)
        }
        drawPopup(c, g)
    }

    private fun drawBackground(c: Canvas, g: GlowEngine) {
        c.drawColor(BG)
        val a = (0.16f * g.intensity * 255f).toInt()
        bgLeft.colorFilter = g.tintFilter
        bgLeft.alpha = a
        bgRight.colorFilter = g.tintFilter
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
            // 1) цветной ореол дракона и рамок
            glowPaint.colorFilter = g.filter
            glowPaint.alpha = g.glowAlpha
            c.drawBitmap(sg, bx, by, glowPaint)
            // 2) аддитивный блик: свет складывается с картинкой, а не перекрывает её
            addPaint.colorFilter = g.filter
            addPaint.alpha = (g.bloomAlpha * 0.4f).toInt()
            c.drawBitmap(sg, bx, by, addPaint)
            // 3) белая сердцевина только на самых ярких пикселях (глаз и жилы дракона, кромки неона)
            addPaint.colorFilter = g.coreFilter
            addPaint.alpha = g.coreAlpha
            c.drawBitmap(sg, bx, by, addPaint)
            addPaint.colorFilter = null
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
                active -> g.activeColor
                else -> g.textColor
            }
            val halo = g.colorWithAlpha(0.30f)
            if (b == TopButton.LANG) {
                textPaint.letterSpacing = 0.025f
                drawText(c, lang.shortName, cx, cy, szLang, color, halo)
                textPaint.letterSpacing = 0f
            } else {
                Icons.forTop(b)?.let { drawIcon(c, it, cx, cy, dp(25f), color, halo) }
            }
        }
    }

    private fun drawCell(c: Canvas, cell: KeyCell, g: GlowEngine, now: Long) {
        val art = cell.art ?: return
        val spec = cell.spec
        val pressed = cell === pressedCell
        val litLeft = (cell.litUntil - now).coerceAtLeast(0L)
        val lf = litLeft / LIT_MS.toFloat()
        val active = (spec.type == KeyType.SHIFT && (shiftOn || capsOn)) ||
            (spec.type == KeyType.MIC && micActive)
        val accent = spec.style == KeyStyle.ACCENT

        // 0..1: насколько клавиша сейчас "горит" (нажата / активна / затухающая вспышка)
        val boost = if (pressed || active) 1f else lf

        c.save()
        if (pressed) c.scale(0.94f, 0.94f, cell.rect.centerX(), cell.rect.centerY())

        // Целые пиксели: векторная графика остаётся резкой
        val bx = (cell.rect.left - art.pad).roundToInt().toFloat()
        val by = (cell.rect.top - art.pad).roundToInt().toFloat()

        // 1) 3D-фаска из тёмной стали
        c.drawBitmap(art.base, bx, by, basePaint)

        // 2) неоновый ореол в цвете подсветки: ADD, поэтому только добавляет света
        val restHalo = if (accent) g.glowAlpha else (g.glowAlpha * 0.80f).toInt()
        val haloA = (restHalo + (255 - restHalo) * boost).toInt().coerceIn(0, 255)
        addPaint.colorFilter = g.tintFilter
        addPaint.alpha = haloA
        c.drawBitmap(art.halo, bx, by, addPaint)
        if (accent || boost > 0f) {
            // второй проход: яркий блик вокруг акцентных и нажатых клавиш
            addPaint.alpha = (g.bloomAlpha * (if (accent) 0.55f + 0.45f * boost else boost)).toInt().coerceIn(0, 255)
            c.drawBitmap(art.halo, bx, by, addPaint)
        }

        // 3) белая сердцевина неоновой трубки (цвет подсветки, смешанный с белым)
        addPaint.colorFilter = hotFilter
        val restCore = (g.coreAlpha * 0.85f).toInt()
        addPaint.alpha = (restCore + (255 - restCore) * boost).toInt().coerceIn(0, 255)
        c.drawBitmap(art.core, bx, by, addPaint)
        addPaint.colorFilter = null

        // ---- содержимое: все символы и иконки берут цвет из одного GlowEngine ----
        var color = when {
            active -> g.activeColor
            accent -> g.accentColor
            else -> g.textColor
        }
        if (litLeft > 0L) color = ColorUtils.blendARGB(color, Color.WHITE, lf)
        val halo = g.colorWithAlpha(0.30f + 0.30f * boost)

        val cx = cell.rect.centerX()
        val cy = cell.rect.centerY()
        when (spec.type) {
            KeyType.SHIFT -> drawIcon(c, if (capsOn) Icons.caps else Icons.shift, cx, cy, dp(22f), color, halo)
            KeyType.BACKSPACE -> drawIcon(c, Icons.backspace, cx, cy, dp(22f), color, halo)
            KeyType.EMOJI -> drawIcon(c, Icons.emoji, cx, cy, dp(22f), color, halo)
            KeyType.MIC -> drawIcon(c, Icons.mic, cx, cy, dp(22f), color, halo)
            KeyType.ENTER -> drawIcon(c, Icons.enter, cx, cy, dp(22f), color, halo)
            KeyType.SPACE -> drawText(c, lang.fullName, cx, cy, szSpace, color, halo)
            else -> drawText(c, labelOf(cell), cx, cy, textSizeFor(spec), color, halo)
        }

        c.restore()
    }

    private fun textSizeFor(spec: KeySpec): Float = when (spec.style) {
        KeyStyle.NUMBER_ROW -> szNum
        KeyStyle.SMALL -> szSmall
        else -> szNormal
    }

    /** Текст с неоновым ореолом: нижний слой чуть толще и цветной, верхний - яркий */
    private fun drawText(c: Canvas, s: String, cx: Float, cy: Float, sizePx: Float, color: Int, halo: Int = 0) {
        textPaint.textSize = sizePx
        textPaint.getFontMetrics(fm)
        val y = cy - (fm.ascent + fm.descent) / 2f
        if (halo != 0) {
            textPaint.style = Paint.Style.FILL_AND_STROKE
            textPaint.strokeWidth = dp(1.5f)
            textPaint.color = halo
            c.drawText(s, cx, y, textPaint)
            textPaint.style = Paint.Style.FILL
            textPaint.strokeWidth = 0f
        }
        textPaint.color = color
        c.drawText(s, cx, y, textPaint)
    }

    private fun drawIcon(c: Canvas, icon: Icon, cx: Float, cy: Float, size: Float, color: Int, halo: Int = 0) {
        val s = size / 24f
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        c.scale(s, s)
        if (halo != 0) {
            iconPaint.style = Paint.Style.STROKE
            iconPaint.strokeWidth = 4.2f
            iconPaint.color = halo
            c.drawPath(icon.stroke, iconPaint)
        }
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
        boxPaint.style = Paint.Style.FILL
        boxPaint.xfermode = g.addMode
        val it = ripples.iterator()
        while (it.hasNext()) {
            val r = it.next()
            val t = (now - r.start) / RIPPLE_MS.toFloat()
            if (t >= 1f) {
                it.remove()
                continue
            }
            val rc = r.cell.rect
            c.save()
            c.clipRect(rc.left - dp(1.2f), rc.top - dp(2f), rc.right + dp(1.2f), rc.bottom + dp(2f))
            val radius = dp(6f) + t * dp(66f)
            val alpha = ((1f - t) * 0.55f * 255f).toInt()
            boxPaint.color = ColorUtils.setAlphaComponent(g.color, alpha)
            c.drawCircle(r.x, r.y, radius, boxPaint)
            boxPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (alpha * 0.6f).toInt())
            c.drawCircle(r.x, r.y, radius * 0.3f, boxPaint)
            c.restore()
        }
        boxPaint.xfermode = null
    }

    /** Неоновый след свайпа: несколько слоёв разной ширины вместо shadowLayer (он не работает в HW) */
    private fun drawTrail(c: Canvas, g: GlowEngine) {
        if (trail.size < 2) return
        trailPath.reset()
        trail.forEachIndexed { i, p ->
            if (i == 0) trailPath.moveTo(p.x, p.y) else trailPath.lineTo(p.x, p.y)
        }
        trailPaint.xfermode = g.addMode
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
        trailPaint.xfermode = null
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
            drawText(c, s, r.centerX(), r.centerY(), szNormal, if (sel) g.color else g.accentColor)
        }
    }
}
