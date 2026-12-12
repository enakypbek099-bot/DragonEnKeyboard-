package com.dragon.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.widget.OverScroller
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Панель смайлов (замена области клавиш, верхняя панель остаётся).
 *
 * Верхняя полоса вкладок (Недавние, смайлы, Стикеры, Мои, в конце Символы), прокручиваемая
 * чистая сетка без рамок вокруг ячеек и нижний ряд: [АБВ] [＋ в «Мои» / ＋ стикер] [стереть].
 * Всё рисуется на Canvas, как KeyboardView.
 *
 * Три темы (prefs.theme):
 *  - DRAGON_RGB  : как раньше, картинки kb_u*, постоянное RGB-переливание (GlowEngine);
 *  - COSMOS_NEON : фиолетово-синяя туманность, мерцающие звёзды, неоновые техно-клавиши (вектор);
 *  - CARBON_RED  : тёмный карбон, красные акценты, стальные функциональные клавиши, без переливания.
 * Для Cosmos и Carbon цвет берётся из фиксированной палитры и от GlowEngine не зависит.
 *
 * Подключение в DragonImeService:
 *   val emoji = EmojiPanel(this, prefs, keyboardView.theme)
 *   emoji.listener = ...
 *   Показ:   keyboardView.setShowKeys(false); emoji.setPanelHeight(keyboardView.keysAreaHeightPx()); emoji.open()
 *   Скрытие: emoji.close(); keyboardView.setShowKeys(true)
 *   Смена темы на лету: emoji.applyTheme() (open() и applyPrefs() тоже подхватывают prefs.theme)
 */
class EmojiPanel(
    context: Context,
    private val prefs: Prefs,
    private val theme: DragonTheme
) : View(context) {

    interface Listener {
        /** Вставить смайл / символ / каомодзи в поле ввода */
        fun onEmojiPicked(value: String)

        /** Одно стирание (вызывается повторно при удержании) */
        fun onEmojiBackspace()

        /** Кнопка АБВ: вернуться к буквам */
        fun onEmojiClose()

        /** Текст, который сохраняется в «Мои» (выделенный или набранный в поле) */
        fun takeMineText(): String

        /** Текст сохранён в «Мои»: сервис очищает его в поле ввода (как в эталоне) */
        fun onMineSaved()

        fun onKeyFeedback()
        fun onToast(message: String)
    }

    private enum class Zone { NONE, TAB, CELL, KEY }

    /** Вид сетки: смайлы, тексты (каомодзи) или крупные стикеры */
    private enum class GridMode { EMOJI, TEXT, STICKER }

    companion object {
        private const val PAD_H = 8f
        private const val PAD_TOP = 3f
        private const val PAD_BOTTOM = 8f
        private const val STRIP_H = 40f
        private const val STRIP_GAP = 6f
        private const val BOTTOM_GAP = 7f
        private const val MIN_GRID = 126f
        private const val DEFAULT_HEIGHT = 260f

        private const val BORDER = 2f
        private const val TAB_PAD = 3f
        private const val TAB_W = 42f
        private const val TAB_GAP = 2f

        private const val CELL_GAP = 3f
        private const val CELL_H_EMOJI = 46f
        private const val CELL_H_TEXT = 42f
        private const val CELL_H_STICKER = 64f
        private const val CELL_RADIUS = 10f
        private const val SIZE_EMOJI = 27f
        private const val SIZE_TEXT = 13f
        private const val SIZE_STICKER = 38f
        private const val KEY_GAP = 3f

        private const val LONG_PRESS_MS = 430L
        private const val REPEAT_DELAY_MS = 380L
        private const val REPEAT_INTERVAL_MS = 55L

        /** Cosmos перерисовывается ~30 раз в секунду (мерцание звёзд), Dragon RGB - на каждый кадр */
        private const val COSMOS_FRAME_MS = 24L
        private const val STAR_COUNT = 72

        private const val TEXT_ABC = "АБВ"
        private const val TEXT_ADD = "＋ в «Мои»"
        private const val TEXT_ADD_STICKER = "＋ стикер"
        private const val TOAST_STICKER_FAIL = "Введите до ${Prefs.MAX_STICKER_LEN} символов"
        private const val TOAST_STICKER_ADDED = "Стикер добавлен ✓"
        private const val TOAST_STICKER_REMOVED = "Стикер удалён"
        private const val TOAST_ADD_FAIL = "Введите до ${Prefs.MAX_MINE_LEN} символов"
        private const val TOAST_ADDED = "Добавлено в «Мои» ✓"
        private const val TOAST_REMOVED = "Удалено из «Мои»"

        private val KEY_WEIGHTS = floatArrayOf(1.2f, 3f, 1.2f)

        // ---- Dragon RGB (как было) ----
        private val BG = 0xFF050506.toInt()
        private val KEY_TEXT = 0xFFD0D2D8.toInt()
        private val CELL_TEXT = 0xFFDFE2E8.toInt()
        private val TAB_IDLE = 0xCCAEB2BA.toInt()
        private val CELL_PRESSED = 0x2EFFFFFF
        private val CELL_CHIP = 0x14FFFFFF
        private val HINT_TEXT = 0x99AEB2BA.toInt()
        private val STRIP_TOP = 0xFF0B0B0E.toInt()
        private val STRIP_BOTTOM = 0xFF050506.toInt()

        // ---- Cosmos Neon ----
        private val ACCENT_CYAN = 0xFF4DE8FF.toInt()
        private val COSMOS_BLUE = 0xFF4B7BFF.toInt()
        private val COSMOS_VIOLET = 0xFFB066FF.toInt()
        private val COSMOS_PINK = 0xFFFF4DD8.toInt()
        private val COSMOS_BG_TOP = 0xFF070420.toInt()
        private val COSMOS_BG_BOTTOM = 0xFF150B3A.toInt()
        private val COSMOS_KEY_TEXT = 0xFFF2F0FF.toInt()
        private val COSMOS_CELL_TEXT = 0xFFEEEBFF.toInt()
        private val COSMOS_TAB_IDLE = 0xCCDCDFFF.toInt()
        private val COSMOS_HINT = 0xAAC9C6FF.toInt()
        private val COSMOS_STRIP_FILL = 0x99070522.toInt()
        private const val COSMOS_PRESSED = 0x364DE8FF
        private const val COSMOS_CHIP = 0x266A5CFF

        // ---- Carbon Red ----
        private val ACCENT_RED = 0xFFFF1E2D.toInt()
        private val CARBON_BG = 0xFF050506.toInt()
        private val CARBON_KEY_TEXT = 0xFFD6D8DD.toInt()
        private val CARBON_STEEL_TEXT = 0xFF121216.toInt()
        private val CARBON_CELL_TEXT = 0xFFDCDEE3.toInt()
        private val CARBON_TAB_IDLE = 0xFFB3202B.toInt()
        private val CARBON_HINT = 0x99B8BCC4.toInt()
        private val CARBON_STRIP_FILL = 0xE0050506.toInt()
        private const val CARBON_PRESSED = 0x38FF1E2D
        private const val CARBON_CHIP = 0x18FFFFFF
    }

    var listener: Listener? = null

    private val density = theme.density
    private val handler = Handler(Looper.getMainLooper())

    /** Текущая тема; обновляется в open(), applyPrefs(), applyTheme() и при подключении к окну */
    private var kb: KbTheme = prefs.theme

    // ------------------------------------------------------------------
    // Данные
    // ------------------------------------------------------------------

    private val tabs: List<String> = EmojiData.TAB_IDS
    private val tabIcons: List<Icon> = tabs.map {
        Icon(PathParser.createPathFromPathData(EmojiData.iconPathData(it)))
    }

    var currentTab: String = EmojiData.ID_RECENT
        private set

    private var items: List<String> = emptyList()
    private var itemWidths = FloatArray(0)
    private var gridMode = GridMode.EMOJI

    // ------------------------------------------------------------------
    // Геометрия
    // ------------------------------------------------------------------

    private var panelHeightPx = 0
    private var bottomInset = 0

    private val stripRect = RectF()
    private val innerRect = RectF()
    private val gridRect = RectF()
    private val keyRects = Array(3) { RectF() }
    private val skinRect = RectF()
    private val tabRect = RectF()
    private val edgeRect = RectF()
    private val innerClip = Path()

    private var cols = 1
    private var rows = 0
    private var cellW = 0f
    private var cellH = 0f
    private var contentH = 0f

    private var gridScrollY = 0f
    private var tabScrollX = 0f

    private val cellRect = RectF()
    private var stripMetal: Shader? = null
    private var stripFill: Shader? = null
    private var stripGlow: Shader? = null

    // ------------------------------------------------------------------
    // Векторные клавиши и полоса для Cosmos / Carbon
    // ------------------------------------------------------------------

    /** Видимая область векторной клавиши (чуть шире самой клавиши) */
    private val keyVis = Array(3) { RectF() }
    private val keyOuter = Array(3) { Path() }
    private val keyInner = Array(3) { Path() }
    private val stripRound = Path()
    private val stripChamfer = Path()

    // Cosmos
    private var cosmosBase: Shader? = null
    private var cosmosNebA: Shader? = null
    private var cosmosNebB: Shader? = null
    private var cosmosNebC: Shader? = null
    private var cosmosEdgeH: Shader? = null
    private var cosmosKeyStroke: Shader? = null
    private var cosmosKeyFill: Shader? = null
    private var cosmosKeyFillOn: Shader? = null

    private val starX = FloatArray(STAR_COUNT)
    private val starY = FloatArray(STAR_COUNT)
    private val starR = FloatArray(STAR_COUNT)
    private val starPhase = FloatArray(STAR_COUNT)
    private val starSpeed = FloatArray(STAR_COUNT)
    private val starTint = IntArray(STAR_COUNT)
    private val starBig = BooleanArray(STAR_COUNT)

    // Carbon
    private var carbonTile: Bitmap? = null
    private var carbonWeave: Shader? = null
    private var carbonGlow: Shader? = null
    private var carbonFrameShader: Shader? = null
    private var carbonBezel: Shader? = null
    private var carbonBlack: Shader? = null
    private var carbonSteel: Shader? = null
    private var carbonRedEdge: Shader? = null
    private var carbonStripEdge: Shader? = null
    private val carbonFrame = Path()

    // ------------------------------------------------------------------
    // Краски
    // ------------------------------------------------------------------

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val bgLeft = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgRight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // ------------------------------------------------------------------
    // Касания и прокрутка
    // ------------------------------------------------------------------

    private val gridScroller = OverScroller(context)
    private val tabScroller = OverScroller(context)
    private val cfg = ViewConfiguration.get(context)
    private val touchSlop = cfg.scaledTouchSlop
    private val minFling = cfg.scaledMinimumFlingVelocity
    private val maxFling = cfg.scaledMaximumFlingVelocity

    private var velocity: VelocityTracker? = null
    private var zone = Zone.NONE
    private var zoneIndex = -1
    private var pressedZone = Zone.NONE
    private var pressedIndex = -1
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var scrolling = false
    private var longFired = false

    private val backRepeat = object : Runnable {
        override fun run() {
            listener?.onKeyFeedback()
            listener?.onEmojiBackspace()
            handler.postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    private val longPress = Runnable {
        if (zone == Zone.CELL && !scrolling && isUserTab()) {
            removeUserAt(zoneIndex)
        }
    }

    init {
        // Звёзды Cosmos: позиции и фазы мерцания фиксированы (одинаковые при каждом запуске)
        val rnd = java.util.Random(20261212L)
        for (i in 0 until STAR_COUNT) {
            starX[i] = rnd.nextFloat()
            starY[i] = rnd.nextFloat()
            starR[i] = 0.5f + rnd.nextFloat() * 0.9f
            starPhase[i] = rnd.nextFloat() * 6.2832f
            starSpeed[i] = 0.0007f + rnd.nextFloat() * 0.0028f
            starTint[i] = when (rnd.nextInt(5)) {
                0 -> 0xFFBFEFFF.toInt()
                1 -> 0xFFE0C4FF.toInt()
                else -> Color.WHITE
            }
            starBig[i] = i % 11 == 0
        }
        selectTab(currentTab)
    }

    // ------------------------------------------------------------------
    // Публичное управление
    // ------------------------------------------------------------------

    /** Высота панели в px (обычно keyboardView.keysAreaHeightPx()) */
    fun setPanelHeight(px: Int) {
        if (panelHeightPx != px) {
            panelHeightPx = px
            requestLayout()
        }
    }

    /** Вызывать при показе панели: обновляет тему и списки, прокручивает вверх */
    fun open() {
        refreshTheme()
        selectTab(currentTab)
        startLoop()
    }

    /** Вызывать при скрытии панели */
    fun close() {
        cancelTouch()
    }

    /** После смены настроек (высота клавиш, шрифт, тема) */
    fun applyPrefs() {
        refreshTheme()
        requestLayout()
        relayout()
        startLoop()
        invalidate()
    }

    /** Подхватывает prefs.theme на лету (без пересоздания панели) */
    fun applyTheme() {
        refreshTheme()
        startLoop()
        invalidate()
    }

    private fun refreshTheme() {
        val t = prefs.theme
        if (t != kb) {
            kb = t
            buildThemeArt()
        }
    }

    fun selectTab(id: String) {
        currentTab = if (id in tabs) id else EmojiData.ID_RECENT
        items = EmojiData.itemsFor(currentTab, prefs)
        gridMode = when {
            EmojiData.isTextTab(currentTab) -> GridMode.TEXT
            EmojiData.isStickerTab(currentTab) -> GridMode.STICKER
            else -> GridMode.EMOJI
        }
        gridScrollY = 0f
        measureItems()
        rebuildGrid()
        ensureTabVisible()
        invalidate()
    }

    // ------------------------------------------------------------------
    // Размеры
    // ------------------------------------------------------------------

    private fun dp(v: Float) = v * density

    private fun sp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private fun keyHeightPx() = dp(prefs.keyHeightDp.toFloat())

    private fun fixedPartsPx(): Float =
        dp(PAD_TOP + STRIP_H + STRIP_GAP + BOTTOM_GAP + PAD_BOTTOM) + keyHeightPx() + bottomInset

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
            relayout()
        }
        return insets
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var w = MeasureSpec.getSize(widthMeasureSpec)
        if (w <= 0) w = resources.displayMetrics.widthPixels
        val minH = fixedPartsPx() + dp(MIN_GRID)
        val want = if (panelHeightPx > 0) panelHeightPx.toFloat() else max(minH, dp(DEFAULT_HEIGHT))
        setMeasuredDimension(w, max(want, minH).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = w * 0.6f
        bgLeft.shader = RadialGradient(0f, h.toFloat(), r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        bgRight.shader = RadialGradient(w.toFloat(), h.toFloat(), r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        relayout()
    }

    /** Раскладка: полоса вкладок, сетка, нижний ряд */
    private fun relayout() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padH = dp(PAD_H)
        val keyH = keyHeightPx()

        stripRect.set(padH, dp(PAD_TOP), w - padH, dp(PAD_TOP + STRIP_H))
        innerRect.set(stripRect)
        innerRect.inset(dp(BORDER), dp(BORDER))
        innerClip.reset()
        innerClip.addRoundRect(innerRect, dp(4f), dp(4f), Path.Direction.CW)

        val keysTop = h - dp(PAD_BOTTOM) - bottomInset - keyH
        val gridTop = stripRect.bottom + dp(STRIP_GAP)
        val gridBottom = max(gridTop + dp(MIN_GRID), keysTop - dp(BOTTOM_GAP))
        gridRect.set(padH, gridTop, w - padH, gridBottom)

        val gap = dp(KEY_GAP)
        var total = 0f
        KEY_WEIGHTS.forEach { total += it }
        val unit = (w - 2 * padH - gap * (KEY_WEIGHTS.size - 1)) / total
        var x = padH
        for (i in keyRects.indices) {
            val kw = unit * KEY_WEIGHTS[i]
            keyRects[i].set(x, keysTop, x + kw, keysTop + keyH)
            x += kw + gap
        }

        // Шейдеры полосы вкладок (Dragon RGB)
        stripMetal = LinearGradient(
            stripRect.left, stripRect.top, stripRect.right, stripRect.bottom,
            intArrayOf(0xFF9AA0A8.toInt(), 0xFF2A2C32.toInt(), 0xFF6C7079.toInt()),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        stripGlow = LinearGradient(
            0f, stripRect.bottom, 0f, stripRect.bottom - stripRect.height() * 0.7f,
            Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        stripFill = LinearGradient(
            0f, innerRect.top, 0f, innerRect.bottom,
            STRIP_TOP, STRIP_BOTTOM, Shader.TileMode.CLAMP
        )

        buildThemeArt()
        rebuildGrid()
        ensureTabVisible()
    }

    // ------------------------------------------------------------------
    // Графика тем Cosmos / Carbon (строится при смене размера или темы, не в кадре)
    // ------------------------------------------------------------------

    private fun buildThemeArt() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        buildStripPaths()
        buildKeyPaths()
        when (kb) {
            KbTheme.COSMOS_NEON -> buildCosmos(w, h)
            KbTheme.CARBON_RED -> buildCarbon(w, h)
            KbTheme.DRAGON_RGB -> Unit
        }
    }

    /** Фаска: большие срезы сверху-слева и снизу-справа, малые на двух других углах */
    private fun chamfer(p: Path, r: RectF, big: Float, small: Float) {
        p.reset()
        p.moveTo(r.left + big, r.top)
        p.lineTo(r.right - small, r.top)
        p.lineTo(r.right, r.top + small)
        p.lineTo(r.right, r.bottom - big)
        p.lineTo(r.right - big, r.bottom)
        p.lineTo(r.left + small, r.bottom)
        p.lineTo(r.left, r.bottom - small)
        p.lineTo(r.left, r.top + big)
        p.close()
    }

    private fun buildStripPaths() {
        edgeRect.set(stripRect)
        edgeRect.inset(dp(0.8f), dp(0.8f))
        stripRound.reset()
        stripRound.addRoundRect(edgeRect, dp(6f), dp(6f), Path.Direction.CW)
        chamfer(stripChamfer, edgeRect, dp(9f), dp(3.5f))
    }

    private fun buildKeyPaths() {
        for (i in keyRects.indices) {
            val v = keyVis[i]
            v.set(keyRects[i])
            v.inset(-dp(1f), -dp(2f))
            val big = min(dp(8f), v.height() * 0.3f)
            val small = big * 0.45f
            chamfer(keyOuter[i], v, big, small)
            edgeRect.set(v)
            edgeRect.inset(dp(1.5f), dp(1.5f))
            chamfer(keyInner[i], edgeRect, big * 0.85f, small * 0.8f)
        }
    }

    private fun buildCosmos(w: Float, h: Float) {
        val kTop = keyVis[0].top
        val kBottom = keyVis[0].bottom
        cosmosBase = LinearGradient(0f, 0f, 0f, h, COSMOS_BG_TOP, COSMOS_BG_BOTTOM, Shader.TileMode.CLAMP)
        cosmosNebA = RadialGradient(
            w * 0.20f, h * 0.70f, w * 0.62f,
            0xAA8A2BFF.toInt(), 0x008A2BFF, Shader.TileMode.CLAMP
        )
        cosmosNebB = RadialGradient(
            w * 0.82f, h * 0.22f, w * 0.55f,
            0x883050FF.toInt(), 0x003050FF, Shader.TileMode.CLAMP
        )
        cosmosNebC = RadialGradient(
            w * 0.55f, h * 1.05f, w * 0.65f,
            0x77E03CD0, 0x00E03CD0, Shader.TileMode.CLAMP
        )
        cosmosEdgeH = LinearGradient(
            stripRect.left, 0f, stripRect.right, 0f,
            intArrayOf(ACCENT_CYAN, COSMOS_BLUE, COSMOS_VIOLET, COSMOS_PINK),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        cosmosKeyStroke = LinearGradient(
            0f, kTop, 0f, kBottom,
            intArrayOf(ACCENT_CYAN, COSMOS_BLUE, COSMOS_VIOLET),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        cosmosKeyFill = LinearGradient(
            0f, kTop, 0f, kBottom,
            0xCC0A0C3A.toInt(), 0xCC2A1066.toInt(), Shader.TileMode.CLAMP
        )
        cosmosKeyFillOn = LinearGradient(
            0f, kTop, 0f, kBottom,
            0xEE1E2D9A.toInt(), 0xEE6A22B8.toInt(), Shader.TileMode.CLAMP
        )
    }

    /** Мелкое карбоновое плетение: плитка из 4 ячеек с разным направлением света */
    private fun makeCarbonTile(): Bitmap {
        var s = max(8, dp(8f).toInt())
        if (s % 2 != 0) s += 1
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint()
        val half = s / 2f
        val dark = 0xFF0B0B0D.toInt()
        val light = 0xFF1E1E22.toInt()
        for (cx in 0..1) {
            for (cy in 0..1) {
                val x = cx * half
                val y = cy * half
                val vertical = (cx + cy) % 2 == 0
                p.shader = if (vertical) {
                    LinearGradient(x, y, x, y + half, dark, light, Shader.TileMode.CLAMP)
                } else {
                    LinearGradient(x, y, x + half, y, light, dark, Shader.TileMode.CLAMP)
                }
                cv.drawRect(x, y, x + half, y + half, p)
            }
        }
        return bmp
    }

    private fun buildCarbon(w: Float, h: Float) {
        val kTop = keyVis[0].top
        val kBottom = keyVis[0].bottom

        val tile = carbonTile ?: makeCarbonTile().also { carbonTile = it }
        carbonWeave = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        carbonGlow = LinearGradient(
            0f, h, 0f, h * 0.45f,
            0x55FF1E2D, 0x00FF1E2D, Shader.TileMode.CLAMP
        )

        // Красная рамка с открытым верхом (верх закрывает верхняя панель клавиатуры)
        val inset = dp(1.5f)
        val bottom = h - bottomInset - dp(3f)
        val cut = dp(10f)
        carbonFrame.reset()
        carbonFrame.moveTo(inset, 0f)
        carbonFrame.lineTo(inset, bottom - cut)
        carbonFrame.lineTo(inset + cut, bottom)
        carbonFrame.lineTo(w - inset - cut, bottom)
        carbonFrame.lineTo(w - inset, bottom - cut)
        carbonFrame.lineTo(w - inset, 0f)
        carbonFrameShader = LinearGradient(
            0f, 0f, 0f, bottom,
            0x66FF1E2D, ACCENT_RED, Shader.TileMode.CLAMP
        )

        carbonBezel = LinearGradient(
            0f, kTop, 0f, kBottom,
            0xFF55575D.toInt(), 0xFF0C0C0E.toInt(), Shader.TileMode.CLAMP
        )
        carbonBlack = LinearGradient(
            0f, kTop, 0f, kBottom,
            0xFF222226.toInt(), 0xFF050506.toInt(), Shader.TileMode.CLAMP
        )
        carbonSteel = LinearGradient(
            0f, kTop, 0f, kBottom,
            intArrayOf(0xFFEDEFF2.toInt(), 0xFFA3A7AE.toInt(), 0xFFD2D5DA.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        carbonRedEdge = LinearGradient(
            0f, kTop, 0f, kBottom,
            0x99FF1E2D.toInt(), ACCENT_RED, Shader.TileMode.CLAMP
        )
        carbonStripEdge = LinearGradient(
            0f, stripRect.top, 0f, stripRect.bottom,
            0x77FF1E2D, ACCENT_RED, Shader.TileMode.CLAMP
        )
    }

    // ------------------------------------------------------------------
    // Сетка
    // ------------------------------------------------------------------

    private fun baseSizePx(): Float = dp(
        when (gridMode) {
            GridMode.TEXT -> SIZE_TEXT
            GridMode.STICKER -> SIZE_STICKER
            GridMode.EMOJI -> SIZE_EMOJI
        }
    )

    /** Вкладки со своим списком, где элемент можно удалить долгим нажатием */
    private fun isUserTab(): Boolean = currentTab == EmojiData.ID_MINE || currentTab == EmojiData.ID_STICKERS

    /** Ширина каждого элемента при базовом размере шрифта (для автоуменьшения длинных) */
    private fun measureItems() {
        itemWidths = FloatArray(items.size)
        val p: Paint
        if (gridMode == GridMode.TEXT) {
            textPaint.typeface = theme.typeface
            textPaint.textSize = baseSizePx()
            p = textPaint
        } else {
            emojiPaint.textSize = baseSizePx()
            p = emojiPaint
        }
        items.forEachIndexed { i, s -> itemWidths[i] = p.measureText(s) }
    }

    private fun rebuildGrid() {
        val gridW = gridRect.width()
        if (gridW <= 0f) return
        val gap = dp(CELL_GAP)

        when (gridMode) {
            GridMode.TEXT -> {
                cols = EmojiData.TEXT_COLUMNS
                cellH = dp(CELL_H_TEXT)
            }
            GridMode.STICKER -> {
                val minCell = dp(EmojiData.STICKER_MIN_DP.toFloat())
                cols = max(1, floor((gridW + gap) / (minCell + gap)).toInt())
                cellH = dp(CELL_H_STICKER)
            }
            GridMode.EMOJI -> {
                val minCell = dp(EmojiData.CELL_MIN_DP.toFloat())
                cols = max(1, floor((gridW + gap) / (minCell + gap)).toInt())
                cellH = dp(CELL_H_EMOJI)
            }
        }
        cellW = (gridW - gap * (cols - 1)) / cols
        rows = if (items.isEmpty()) 0 else ceil(items.size / cols.toFloat()).toInt()
        contentH = if (rows == 0) 0f else rows * cellH + (rows - 1) * gap
        gridScrollY = gridScrollY.coerceIn(0f, maxGridScroll())
    }

    private fun maxGridScroll(): Float = max(0f, contentH - gridRect.height())

    private fun maxTabScroll(): Float {
        val n = tabs.size
        val total = n * dp(TAB_W) + (n - 1) * dp(TAB_GAP) + 2 * dp(TAB_PAD)
        return max(0f, total - innerRect.width())
    }

    private fun scrollGridBy(d: Float) {
        gridScrollY = (gridScrollY + d).coerceIn(0f, maxGridScroll())
        invalidate()
    }

    private fun scrollTabsBy(d: Float) {
        tabScrollX = (tabScrollX + d).coerceIn(0f, maxTabScroll())
        invalidate()
    }

    /** Прокручивает полосу так, чтобы выбранная вкладка была видна целиком */
    private fun ensureTabVisible() {
        if (innerRect.width() <= 0f) return
        val idx = tabs.indexOf(currentTab)
        if (idx < 0) return
        val left = dp(TAB_PAD) + idx * (dp(TAB_W) + dp(TAB_GAP))
        val right = left + dp(TAB_W)
        val vw = innerRect.width()
        if (left - tabScrollX < dp(TAB_PAD)) {
            tabScrollX = left - dp(TAB_PAD)
        } else if (right - tabScrollX > vw - dp(TAB_PAD)) {
            tabScrollX = right - vw + dp(TAB_PAD)
        }
        tabScrollX = tabScrollX.coerceIn(0f, maxTabScroll())
    }

    private fun tabIndexAt(x: Float): Int {
        val lx = x - innerRect.left + tabScrollX - dp(TAB_PAD)
        if (lx < 0f) return -1
        val step = dp(TAB_W) + dp(TAB_GAP)
        val idx = floor(lx / step).toInt()
        if (idx !in tabs.indices) return -1
        return if (lx - idx * step <= dp(TAB_W)) idx else -1
    }

    private fun cellIndexAt(x: Float, y: Float): Int {
        if (!gridRect.contains(x, y) || cellW <= 0f) return -1
        val gap = dp(CELL_GAP)
        val lx = x - gridRect.left
        val ly = y - gridRect.top + gridScrollY
        val col = floor(lx / (cellW + gap)).toInt()
        val row = floor(ly / (cellH + gap)).toInt()
        if (col !in 0 until cols || row < 0) return -1
        if (lx - col * (cellW + gap) > cellW || ly - row * (cellH + gap) > cellH) return -1
        val i = row * cols + col
        return if (i < items.size) i else -1
    }

    private fun keyIndexAt(x: Float, y: Float): Int {
        val hx = dp(KEY_GAP) / 2f
        val vy = dp(4f)
        for (i in keyRects.indices) {
            val r = keyRects[i]
            if (x >= r.left - hx && x <= r.right + hx && y >= r.top - vy && y <= r.bottom + vy) return i
        }
        return -1
    }

    // ------------------------------------------------------------------
    // Действия
    // ------------------------------------------------------------------

    private fun pick(index: Int) {
        val v = items.getOrNull(index) ?: return
        val l = listener ?: return
        l.onKeyFeedback()
        l.onEmojiPicked(v)
        if (gridMode != GridMode.STICKER) prefs.pushRecent(v)
    }

    /** Нижняя кнопка: на вкладке «Стикеры» сохраняет текст в стикеры, на остальных в «Мои» */
    private fun addCurrent() {
        if (currentTab == EmojiData.ID_STICKERS) addSticker() else addMine()
    }

    private fun addSticker() {
        val l = listener ?: return
        if (!prefs.addSticker(l.takeMineText())) {
            l.onToast(TOAST_STICKER_FAIL)
            return
        }
        l.onMineSaved()
        selectTab(EmojiData.ID_STICKERS)
        l.onToast(TOAST_STICKER_ADDED)
    }

    private fun addMine() {
        val l = listener ?: return
        if (!prefs.addMine(l.takeMineText())) {
            l.onToast(TOAST_ADD_FAIL)
            return
        }
        l.onMineSaved()
        selectTab(EmojiData.ID_MINE)
        l.onToast(TOAST_ADDED)
    }

    /** Долгое нажатие на элемент вкладки «Мои» или «Стикеры» удаляет его */
    private fun removeUserAt(index: Int) {
        val tab = currentTab
        val stickers = tab == EmojiData.ID_STICKERS
        val list = (if (stickers) prefs.stickers else prefs.mineEmoji).toMutableList()
        if (index !in list.indices || index !in items.indices || list[index] != items[index]) return
        list.removeAt(index)
        if (stickers) prefs.stickers = list else prefs.mineEmoji = list
        longFired = true
        pressedZone = Zone.NONE
        pressedIndex = -1
        val keepScroll = gridScrollY
        selectTab(tab)
        gridScrollY = keepScroll.coerceIn(0f, maxGridScroll())
        listener?.onKeyFeedback()
        listener?.onToast(if (stickers) TOAST_STICKER_REMOVED else TOAST_REMOVED)
    }

    // ------------------------------------------------------------------
    // Касания
    // ------------------------------------------------------------------

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(e)
            MotionEvent.ACTION_MOVE -> onMove(e)
            MotionEvent.ACTION_UP -> onUp(e)
            MotionEvent.ACTION_CANCEL -> cancelTouch()
        }
        return true
    }

    private fun onDown(e: MotionEvent) {
        parent?.requestDisallowInterceptTouchEvent(true)
        gridScroller.forceFinished(true)
        tabScroller.forceFinished(true)
        cancelTouch()

        downX = e.x; downY = e.y
        lastX = e.x; lastY = e.y
        scrolling = false
        longFired = false
        velocity = VelocityTracker.obtain().also { it.addMovement(e) }

        when {
            stripRect.contains(e.x, e.y) -> {
                zone = Zone.TAB
                zoneIndex = tabIndexAt(e.x)
            }
            gridRect.contains(e.x, e.y) -> {
                zone = Zone.CELL
                zoneIndex = cellIndexAt(e.x, e.y)
            }
            else -> {
                val k = keyIndexAt(e.x, e.y)
                zone = if (k >= 0) Zone.KEY else Zone.NONE
                zoneIndex = k
            }
        }
        pressedZone = if (zoneIndex >= 0) zone else Zone.NONE
        pressedIndex = zoneIndex

        // Стирание: сразу одно, потом автоповтор при удержании (как в эталоне)
        if (zone == Zone.KEY && zoneIndex == 2) {
            listener?.onKeyFeedback()
            listener?.onEmojiBackspace()
            handler.postDelayed(backRepeat, REPEAT_DELAY_MS)
        }
        if (zone == Zone.CELL && zoneIndex >= 0 && isUserTab()) {
            handler.postDelayed(longPress, LONG_PRESS_MS)
        }
        invalidate()
    }

    private fun onMove(e: MotionEvent) {
        velocity?.addMovement(e)
        val dx = e.x - lastX
        val dy = e.y - lastY
        lastX = e.x
        lastY = e.y

        if (!scrolling && (zone == Zone.TAB || zone == Zone.CELL)) {
            if (abs(e.x - downX) > touchSlop || abs(e.y - downY) > touchSlop) {
                scrolling = true
                handler.removeCallbacks(longPress)
                pressedZone = Zone.NONE
                pressedIndex = -1
            }
        }
        if (scrolling) {
            if (zone == Zone.TAB) scrollTabsBy(-dx) else scrollGridBy(-dy)
        }
        if (zone == Zone.KEY && zoneIndex != 2) {
            // Палец ушёл с кнопки: подсветка гаснет, нажатие не сработает
            val inside = keyIndexAt(e.x, e.y) == zoneIndex
            val want = if (inside) zoneIndex else -1
            if (pressedIndex != want) {
                pressedIndex = want
                pressedZone = if (inside) Zone.KEY else Zone.NONE
                invalidate()
            }
        }
    }

    private fun onUp(e: MotionEvent) {
        handler.removeCallbacks(longPress)
        handler.removeCallbacks(backRepeat)
        velocity?.addMovement(e)

        if (scrolling) {
            velocity?.let { vt ->
                vt.computeCurrentVelocity(1000, maxFling.toFloat())
                if (zone == Zone.TAB && abs(vt.xVelocity) > minFling) {
                    tabScroller.fling(
                        tabScrollX.toInt(), 0, (-vt.xVelocity).toInt(), 0,
                        0, maxTabScroll().toInt(), 0, 0
                    )
                } else if (zone == Zone.CELL && abs(vt.yVelocity) > minFling) {
                    gridScroller.fling(
                        0, gridScrollY.toInt(), 0, (-vt.yVelocity).toInt(),
                        0, 0, 0, maxGridScroll().toInt()
                    )
                }
            }
        } else if (!longFired && zoneIndex >= 0) {
            when (zone) {
                Zone.TAB -> if (tabIndexAt(e.x) == zoneIndex) selectTab(tabs[zoneIndex])
                Zone.CELL -> if (cellIndexAt(e.x, e.y) == zoneIndex) pick(zoneIndex)
                Zone.KEY -> if (keyIndexAt(e.x, e.y) == zoneIndex) {
                    when (zoneIndex) {
                        0 -> {
                            listener?.onKeyFeedback()
                            listener?.onEmojiClose()
                        }
                        1 -> addCurrent()
                    }
                }
                Zone.NONE -> Unit
            }
        }
        velocity?.recycle()
        velocity = null
        // resetPress() вызывает invalidate(): инерция прокрутки стартует в onDraw
        resetPress()
    }

    private fun cancelTouch() {
        handler.removeCallbacks(longPress)
        handler.removeCallbacks(backRepeat)
        velocity?.recycle()
        velocity = null
        resetPress()
    }

    private fun resetPress() {
        zone = Zone.NONE
        zoneIndex = -1
        pressedZone = Zone.NONE
        pressedIndex = -1
        scrolling = false
        invalidate()
    }

    // ------------------------------------------------------------------
    // Цикл анимации
    // Dragon RGB: цвет меняется постоянно (каждый кадр). Cosmos: мерцание звёзд (~30 кадров/с).
    // Carbon: статичен, перерисовывается только при касаниях и прокрутке.
    // ------------------------------------------------------------------

    private var running = false

    private fun animated(): Boolean = kb != KbTheme.CARBON_RED

    private val frame = object : Runnable {
        override fun run() {
            if (isAttachedToWindow && visibility == VISIBLE && windowVisibility == VISIBLE && animated()) {
                invalidate()
                if (kb == KbTheme.DRAGON_RGB) {
                    postOnAnimation(this)
                } else {
                    postOnAnimationDelayed(this, COSMOS_FRAME_MS)
                }
            } else {
                running = false
            }
        }
    }

    private fun startLoop() {
        if (!running && animated()) {
            running = true
            postOnAnimation(frame)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshTheme()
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
        cancelTouch()
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------
    // Палитра по темам
    // ------------------------------------------------------------------

    /** Главный акцентный цвет темы (подчёркивание вкладки, подсветка нажатия) */
    private fun accent(g: GlowEngine): Int = when (kb) {
        KbTheme.DRAGON_RGB -> g.color
        KbTheme.COSMOS_NEON -> ACCENT_CYAN
        KbTheme.CARBON_RED -> ACCENT_RED
    }

    private fun tabIdleColor(): Int = when (kb) {
        KbTheme.DRAGON_RGB -> TAB_IDLE
        KbTheme.COSMOS_NEON -> COSMOS_TAB_IDLE
        KbTheme.CARBON_RED -> CARBON_TAB_IDLE
    }

    private fun cellTextColor(): Int = when (kb) {
        KbTheme.DRAGON_RGB -> CELL_TEXT
        KbTheme.COSMOS_NEON -> COSMOS_CELL_TEXT
        KbTheme.CARBON_RED -> CARBON_CELL_TEXT
    }

    private fun cellPressedColor(): Int = when (kb) {
        KbTheme.DRAGON_RGB -> CELL_PRESSED
        KbTheme.COSMOS_NEON -> COSMOS_PRESSED
        KbTheme.CARBON_RED -> CARBON_PRESSED
    }

    private fun cellChipColor(): Int = when (kb) {
        KbTheme.DRAGON_RGB -> CELL_CHIP
        KbTheme.COSMOS_NEON -> COSMOS_CHIP
        KbTheme.CARBON_RED -> CARBON_CHIP
    }

    private fun hintColor(): Int = when (kb) {
        KbTheme.DRAGON_RGB -> HINT_TEXT
        KbTheme.COSMOS_NEON -> COSMOS_HINT
        KbTheme.CARBON_RED -> CARBON_HINT
    }

    // ------------------------------------------------------------------
    // Отрисовка
    // ------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        if (kb.hasRgbCycle) theme.tick()
        var flinging = false
        if (gridScroller.computeScrollOffset()) {
            gridScrollY = gridScroller.currY.toFloat().coerceIn(0f, maxGridScroll())
            flinging = true
        }
        if (tabScroller.computeScrollOffset()) {
            tabScrollX = tabScroller.currX.toFloat().coerceIn(0f, maxTabScroll())
            flinging = true
        }
        val g = theme.glow

        drawBackground(c, g)
        drawTabs(c, g)
        drawGrid(c)
        drawKeys(c, g)

        // Инерция прокрутки не зависит от цикла анимации (у Carbon цикла нет)
        if (flinging) postInvalidateOnAnimation()
    }

    private fun drawBackground(c: Canvas, g: GlowEngine) {
        when (kb) {
            KbTheme.DRAGON_RGB -> {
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
            KbTheme.COSMOS_NEON -> drawCosmosBackground(c)
            KbTheme.CARBON_RED -> drawCarbonBackground(c)
        }
    }

    /** Туманность (три «дышащих» пятна) и мерцающие звёзды */
    private fun drawCosmosBackground(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val base = cosmosBase
        if (base == null) {
            c.drawColor(COSMOS_BG_TOP)
            return
        }
        val t = SystemClock.uptimeMillis().toDouble()
        val breatheA = (0.86 + 0.14 * sin(t / 2600.0)).toFloat()
        val breatheB = (0.86 + 0.14 * sin(t / 3100.0 + 1.7)).toFloat()
        val breatheC = (0.86 + 0.14 * sin(t / 3700.0 + 3.1)).toFloat()

        fillPaint.colorFilter = null
        fillPaint.shader = base
        fillPaint.alpha = 255
        c.drawRect(0f, 0f, w, h, fillPaint)

        fillPaint.shader = cosmosNebA
        fillPaint.alpha = (255f * breatheA).toInt()
        c.drawRect(0f, 0f, w, h, fillPaint)

        fillPaint.shader = cosmosNebB
        fillPaint.alpha = (255f * breatheB).toInt()
        c.drawRect(0f, 0f, w, h, fillPaint)

        fillPaint.shader = cosmosNebC
        fillPaint.alpha = (255f * breatheC).toInt()
        c.drawRect(0f, 0f, w, h, fillPaint)

        fillPaint.shader = null
        fillPaint.alpha = 255
        drawStars(c, w, h, t)
    }

    private fun drawStars(c: Canvas, w: Float, h: Float, t: Double) {
        fillPaint.shader = null
        linePaint.shader = null
        linePaint.strokeWidth = dp(0.7f)
        for (i in 0 until STAR_COUNT) {
            val tw = (0.5 + 0.5 * sin(t * starSpeed[i] + starPhase[i])).toFloat()
            val big = starBig[i]
            val bright = if (big) 1f else 0.75f
            val a = (30f + 225f * tw * bright).toInt().coerceIn(0, 255)
            val x = starX[i] * w
            val y = starY[i] * h
            fillPaint.color = ColorUtils.setAlphaComponent(starTint[i], a)
            c.drawCircle(x, y, dp(starR[i]) * (if (big) 1.5f else 1f), fillPaint)
            if (big) {
                linePaint.color = ColorUtils.setAlphaComponent(starTint[i], (a * 0.7f).toInt())
                val len = dp(2.5f + 3.5f * tw)
                c.drawLine(x - len, y, x + len, y, linePaint)
                c.drawLine(x, y - len, x, y + len, linePaint)
            }
        }
    }

    /** Тёмный карбон, красное свечение снизу и красная рамка (без RGB-переливания) */
    private fun drawCarbonBackground(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        c.drawColor(CARBON_BG)

        fillPaint.colorFilter = null
        fillPaint.shader = carbonWeave
        fillPaint.alpha = 255
        c.drawRect(0f, 0f, w, h, fillPaint)

        fillPaint.shader = carbonGlow
        fillPaint.alpha = 255
        c.drawRect(0f, h * 0.45f, w, h, fillPaint)
        fillPaint.shader = null

        strokePath(c, carbonFrame, null, ACCENT_RED, dp(6f), 0x22)
        strokePath(c, carbonFrame, carbonFrameShader, ACCENT_RED, dp(2f), 255)
    }

    /**
     * Обводка контура. С шейдером alpha умножается на прозрачность шейдера,
     * без шейдера alpha кладётся в цвет.
     */
    private fun strokePath(c: Canvas, path: Path, shader: Shader?, color: Int, width: Float, alpha: Int) {
        linePaint.shader = shader
        linePaint.color = color
        linePaint.strokeWidth = width
        if (shader != null) {
            linePaint.alpha = alpha
        } else {
            linePaint.color = ColorUtils.setAlphaComponent(color, alpha)
        }
        c.drawPath(path, linePaint)
    }

    private fun drawTabs(c: Canvas, g: GlowEngine) {
        if (stripRect.width() <= 0f) return
        val accent = accent(g)

        drawStripBase(c, g)

        c.save()
        c.clipPath(innerClip)
        val step = dp(TAB_W) + dp(TAB_GAP)
        val top = innerRect.top + dp(TAB_PAD)
        val bottom = innerRect.bottom - dp(TAB_PAD)
        tabs.forEachIndexed { i, id ->
            val left = innerRect.left + dp(TAB_PAD) + i * step - tabScrollX
            if (left + dp(TAB_W) < innerRect.left || left > innerRect.right) return@forEachIndexed
            tabRect.set(left, top, left + dp(TAB_W), bottom)
            val active = id == currentTab
            val pressed = pressedZone == Zone.TAB && pressedIndex == i

            if (active || pressed) {
                fillPaint.shader = null
                fillPaint.color = if (kb == KbTheme.DRAGON_RGB) {
                    ColorUtils.setAlphaComponent(Color.WHITE, if (active) 13 else 26)
                } else {
                    ColorUtils.setAlphaComponent(accent, if (active) 0x26 else 0x40)
                }
                c.drawRoundRect(tabRect, dp(6f), dp(6f), fillPaint)
            }
            if (active) {
                // inset-подчёркивание цветом акцента
                fillPaint.shader = null
                fillPaint.color = accent
                c.drawRect(tabRect.left + dp(3f), tabRect.bottom - dp(2f), tabRect.right - dp(3f), tabRect.bottom, fillPaint)
            }
            val color = if (active) accent else tabIdleColor()
            drawIcon(c, tabIcons[i], tabRect.centerX(), tabRect.centerY(), dp(19f), 1.8f, color)
        }
        c.restore()
    }

    /** Рамка и заливка полосы вкладок под каждую тему */
    private fun drawStripBase(c: Canvas, g: GlowEngine) {
        when (kb) {
            KbTheme.DRAGON_RGB -> {
                val r = dp(6f)

                // Рамка: металлический градиент + подсветка снизу, внутри тёмная заливка
                stripPaint.style = Paint.Style.FILL
                stripPaint.colorFilter = null
                stripPaint.alpha = 255
                stripPaint.shader = stripMetal
                c.drawRoundRect(stripRect, r, r, stripPaint)

                stripPaint.shader = stripGlow
                stripPaint.colorFilter = PorterDuffColorFilter(g.color, PorterDuff.Mode.SRC_IN)
                stripPaint.alpha = (g.intensity * 255f).toInt()
                c.drawRoundRect(stripRect, r, r, stripPaint)

                stripPaint.colorFilter = null
                stripPaint.alpha = 255
                stripPaint.shader = stripFill
                c.drawRoundRect(innerRect, dp(4f), dp(4f), stripPaint)
                stripPaint.shader = null
            }
            KbTheme.COSMOS_NEON -> {
                fillPaint.shader = null
                fillPaint.color = COSMOS_STRIP_FILL
                c.drawPath(stripRound, fillPaint)
                strokePath(c, stripRound, cosmosEdgeH, ACCENT_CYAN, dp(5f), 0x22)
                strokePath(c, stripRound, cosmosEdgeH, ACCENT_CYAN, dp(1.5f), 255)
            }
            KbTheme.CARBON_RED -> {
                fillPaint.shader = null
                fillPaint.color = CARBON_STRIP_FILL
                c.drawPath(stripChamfer, fillPaint)
                strokePath(c, stripChamfer, null, ACCENT_RED, dp(5f), 0x22)
                strokePath(c, stripChamfer, carbonStripEdge, ACCENT_RED, dp(1.5f), 255)
            }
        }
    }

    private fun drawGrid(c: Canvas) {
        if (items.isEmpty()) {
            drawHint(c)
            return
        }
        if (cellH <= 0f || gridRect.height() <= 0f) return
        val gap = dp(CELL_GAP)
        val step = cellH + gap
        val firstRow = max(0, floor(gridScrollY / step).toInt())
        val lastRow = min(rows - 1, floor((gridScrollY + gridRect.height()) / step).toInt())

        val textMode = gridMode == GridMode.TEXT
        val baseSize = baseSizePx()
        val limit = cellW - dp(8f)
        val radius = dp(CELL_RADIUS)
        val p = if (textMode) textPaint else emojiPaint
        if (textMode) textPaint.typeface = theme.typeface
        p.color = cellTextColor()
        p.clearShadowLayer()
        val pressedColor = cellPressedColor()
        val chipColor = cellChipColor()

        c.save()
        c.clipRect(gridRect)
        fillPaint.shader = null
        for (row in firstRow..lastRow) {
            for (col in 0 until cols) {
                val i = row * cols + col
                if (i >= items.size) break
                val x = gridRect.left + col * (cellW + gap)
                val y = gridRect.top + row * step - gridScrollY
                val pressed = pressedZone == Zone.CELL && pressedIndex == i

                // Без рамок: только мягкая подсветка под пальцем (у текстов и стикеров лёгкая плашка)
                cellRect.set(x, y, x + cellW, y + cellH)
                if (pressed) {
                    fillPaint.color = pressedColor
                    c.drawRoundRect(cellRect, radius, radius, fillPaint)
                } else if (gridMode != GridMode.EMOJI) {
                    fillPaint.color = chipColor
                    c.drawRoundRect(cellRect, radius, radius, fillPaint)
                }

                val w = itemWidths.getOrElse(i) { 0f }
                val size = if (w > limit && w > 0f) max(baseSize * limit / w, baseSize * 0.55f) else baseSize
                p.textSize = size
                val fm = p.fontMetrics
                c.drawText(items[i], cellRect.centerX(), cellRect.centerY() - (fm.ascent + fm.descent) / 2f, p)
            }
        }
        c.restore()
    }

    /** Подсказка, когда список вкладки пуст (Недавние, Стикеры, «Мои») */
    private fun drawHint(c: Canvas) {
        val text = when (currentTab) {
            EmojiData.ID_RECENT -> "Здесь появятся недавние смайлы"
            EmojiData.ID_STICKERS -> "Стикеров пока нет\nНаберите текст в поле и нажмите «＋ стикер»"
            EmojiData.ID_MINE -> "Здесь пусто\nНаберите смайл в поле и нажмите «＋ в «Мои»»"
            else -> return
        }
        textPaint.typeface = theme.typeface
        textPaint.textSize = dp(13f)
        textPaint.color = hintColor()
        textPaint.clearShadowLayer()
        val lines = text.split("\n")
        val lh = dp(20f)
        var y = gridRect.centerY() - lh * (lines.size - 1) / 2f
        for (line in lines) {
            val fm = textPaint.fontMetrics
            c.drawText(line, gridRect.centerX(), y - (fm.ascent + fm.descent) / 2f, textPaint)
            y += lh
        }
    }

    private fun drawKeys(c: Canvas, g: GlowEngine) {
        val skin = theme.skin
        textPaint.typeface = theme.typeface

        for (i in keyRects.indices) {
            val r = keyRects[i]
            val pressed = pressedZone == Zone.KEY && pressedIndex == i
            // В Carbon «АБВ» и стирание - стальные клавиши (как функциональные в эталоне)
            val steel = kb == KbTheme.CARBON_RED && i != 1

            c.save()
            if (pressed) c.scale(0.94f, 0.94f, r.centerX(), r.centerY())

            when (kb) {
                KbTheme.DRAGON_RGB -> {
                    // Рамка выходит за пределы клавиши (inset: -3px -2px в эталоне)
                    skinRect.set(r)
                    skinRect.inset(-dp(2f), -dp(3f))
                    val hB = KeySkin.borderFor(r.width(), density)
                    val vB = min(dp(12f), skinRect.height() * 0.32f)

                    skin.keyBase.draw(c, skinRect, hB, vB, hB, vB, basePaint)
                    glowPaint.colorFilter = g.filter
                    glowPaint.alpha = if (pressed) 255 else g.glowAlpha
                    skin.keyGlow.draw(c, skinRect, hB, vB, hB, vB, glowPaint)
                }
                KbTheme.COSMOS_NEON -> drawCosmosKey(c, i, pressed)
                KbTheme.CARBON_RED -> drawCarbonKey(c, i, pressed, steel)
            }

            val color = when (kb) {
                KbTheme.DRAGON_RGB -> if (pressed) Color.WHITE else KEY_TEXT
                KbTheme.COSMOS_NEON -> if (pressed) Color.WHITE else COSMOS_KEY_TEXT
                KbTheme.CARBON_RED -> when {
                    steel -> CARBON_STEEL_TEXT
                    pressed -> Color.WHITE
                    else -> CARBON_KEY_TEXT
                }
            }
            when (kb) {
                KbTheme.DRAGON_RGB -> {
                    if (pressed) {
                        textPaint.setShadowLayer(dp(17f), 0f, 0f, g.color)
                    } else {
                        textPaint.setShadowLayer(dp(3f), 0f, dp(1f), Color.BLACK)
                    }
                }
                KbTheme.COSMOS_NEON -> {
                    if (pressed) {
                        textPaint.setShadowLayer(dp(15f), 0f, 0f, ACCENT_CYAN)
                    } else {
                        textPaint.setShadowLayer(dp(7f), 0f, 0f, 0x884DE8FF.toInt())
                    }
                }
                KbTheme.CARBON_RED -> {
                    when {
                        steel -> textPaint.clearShadowLayer()
                        pressed -> textPaint.setShadowLayer(dp(15f), 0f, 0f, ACCENT_RED)
                        else -> textPaint.setShadowLayer(dp(3f), 0f, dp(1f), Color.BLACK)
                    }
                }
            }
            when (i) {
                0 -> drawLabel(c, TEXT_ABC, r.centerX(), r.centerY(), sp(14f), color)
                1 -> drawLabel(
                    c,
                    if (currentTab == EmojiData.ID_STICKERS) TEXT_ADD_STICKER else TEXT_ADD,
                    r.centerX(), r.centerY(), sp(14f), color
                )
                else -> drawIcon(c, Icons.backspace, r.centerX(), r.centerY(), dp(22f), 2f, color)
            }
            textPaint.clearShadowLayer()
            c.restore()
        }
    }

    /** Cosmos: тёмное стекло, неоновая обводка циан → фиолет, фаски и «схемные» точки по углам */
    private fun drawCosmosKey(c: Canvas, i: Int, pressed: Boolean) {
        val outer = keyOuter[i]
        val inner = keyInner[i]
        val v = keyVis[i]

        fillPaint.shader = if (pressed) cosmosKeyFillOn else cosmosKeyFill
        fillPaint.alpha = 255
        c.drawPath(inner, fillPaint)
        fillPaint.shader = null

        if (pressed) {
            strokePath(c, outer, null, ACCENT_CYAN, dp(8f), 0x30)
            strokePath(c, outer, null, ACCENT_CYAN, dp(4.5f), 0x55)
        } else {
            strokePath(c, outer, cosmosKeyStroke, ACCENT_CYAN, dp(4f), 0x28)
        }
        strokePath(c, outer, cosmosKeyStroke, ACCENT_CYAN, dp(1.6f), 255)

        fillPaint.color = ACCENT_CYAN
        c.drawCircle(v.right - dp(6f), v.top + dp(3.6f), dp(1.3f), fillPaint)
        fillPaint.color = COSMOS_VIOLET
        c.drawCircle(v.left + dp(6f), v.bottom - dp(3.6f), dp(1.3f), fillPaint)
    }

    /** Carbon: чёрная плитка со стальной фаской и красной кромкой; «АБВ» и стирание - стальные */
    private fun drawCarbonKey(c: Canvas, i: Int, pressed: Boolean, steel: Boolean) {
        val outer = keyOuter[i]
        val inner = keyInner[i]
        val v = keyVis[i]

        fillPaint.shader = carbonBezel
        fillPaint.alpha = 255
        c.drawPath(outer, fillPaint)

        fillPaint.shader = if (steel) carbonSteel else carbonBlack
        fillPaint.alpha = 255
        c.drawPath(inner, fillPaint)

        fillPaint.shader = null
        if (pressed) {
            fillPaint.color = 0x66FF1E2D
            c.drawPath(inner, fillPaint)
            strokePath(c, outer, null, ACCENT_RED, dp(8f), 0x30)
            strokePath(c, outer, null, ACCENT_RED, dp(4.5f), 0x55)
        }
        strokePath(c, outer, carbonRedEdge, ACCENT_RED, dp(1.3f), 255)

        fillPaint.color = ACCENT_RED
        c.drawCircle(v.right - dp(6f), v.bottom - dp(4.2f), dp(1.5f), fillPaint)
        if (steel) {
            c.drawCircle(v.left + dp(6f), v.top + dp(4f), dp(1.5f), fillPaint)
        } else {
            // Три короткие риски слева снизу, как на клавишах эталона
            linePaint.shader = null
            linePaint.color = 0x55FFFFFF
            linePaint.strokeWidth = dp(1f)
            for (k in 0..2) {
                val y = v.bottom - dp(7f + k * 2.4f)
                c.drawLine(v.left + dp(5f), y, v.left + dp(5f) + dp(6f - k * 1.5f), y, linePaint)
            }
        }
    }

    private fun drawLabel(c: Canvas, s: String, cx: Float, cy: Float, sizePx: Float, color: Int) {
        textPaint.textSize = sizePx
        textPaint.color = color
        val fm = textPaint.fontMetrics
        c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawIcon(
        c: Canvas,
        icon: Icon,
        cx: Float,
        cy: Float,
        size: Float,
        strokeWidth: Float,
        color: Int
    ) {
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
        iconPaint.strokeWidth = strokeWidth
        iconPaint.color = color
        c.drawPath(icon.stroke, iconPaint)
        c.restore()
    }
}
