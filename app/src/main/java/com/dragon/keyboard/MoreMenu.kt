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
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Меню «...» (как в Samsung Keyboard): сетка дополнительных режимов.
 * Заменяет область клавиш, верхняя панель остаётся.
 *
 *   [Одной рукой] [Плавающая] [Темы]      [Плеер]
 *   [История]     [Калькулятор] [Стикеры] [Закрыть]
 *
 * Три темы (prefs.theme, как в KeyboardView / EmojiPanel):
 *  - DRAGON_RGB  : картинки клавиш KeySkin и переливающаяся RGB-подсветка (GlowEngine), как раньше;
 *  - COSMOS_NEON : туманность и мерцающие звёзды, тёмное стекло с неоновой обводкой циан -> фиолет;
 *  - CARBON_RED  : карбоновое плетение, красная рамка и свечение, чёрные плитки со стальной
 *                  фаской, «Закрыть» - стальная плитка; без переливания (перерисовка только при касаниях).
 *
 * Подключение в DragonImeService:
 *   Показ:   keyboard.setShowKeys(false); more.setPanelHeight(keyboard.keysAreaHeightPx()); more.open()
 *   Скрытие: more.close(); keyboard.setShowKeys(true)
 *   Смена темы на лету: keyboard.applyPrefs() затем more.applyTheme()
 *   (open() и applyPrefs() тоже подхватывают prefs.theme)
 */
class MoreMenu(
    context: Context,
    private val prefs: Prefs,
    private val theme: DragonTheme
) : View(context) {

    enum class Item { ONE_HAND, FLOATING, THEMES, PLAYER, HISTORY, CALCULATOR, STICKERS, CLOSE }

    interface Listener {
        /** Выбран пункт меню */
        fun onMoreItem(item: Item)

        /** Звук / вибро нажатия */
        fun onMoreFeedback()
    }

    private class Tile(val item: Item, val icon: Icon) {
        val rect = RectF()
    }

    /** Свои иконки меню (сетка 24x24, обводка 2) */
    private object MoreIcons {
        private fun d(s: String): Path = PathParser.createPathFromPathData(s)

        private fun rr(x: Float, y: Float, w: Float, h: Float, r: Float): Path =
            Path().apply { addRoundRect(RectF(x, y, x + w, y + h), r, r, Path.Direction.CW) }

        private fun circle(cx: Float, cy: Float, r: Float): Path =
            Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }

        private fun join(vararg p: Path): Path = Path().also { out -> p.forEach { out.addPath(it) } }

        /** Телефон со стрелкой в сторону */
        val oneHand: Icon by lazy {
            Icon(join(rr(10f, 3f, 10f, 18f, 2.5f), d("M7 12H2M4.5 9.5L2 12l2.5 2.5M14 18h2")))
        }

        /** Два наложенных окна */
        val floating: Icon by lazy {
            Icon(join(rr(3f, 4f, 13f, 10f, 2f), rr(8f, 10f, 13f, 10f, 2f)))
        }

        /** Палитра */
        val themes: Icon by lazy {
            Icon(join(circle(12f, 12f, 9f), d("M8 10h.01M12 7.5h.01M16 10h.01M8.5 15h.01")))
        }

        /** Наклейка с загнутым уголком */
        val stickers: Icon by lazy {
            Icon(
                join(
                    d("M20 12V7a3 3 0 0 0-3-3H7a3 3 0 0 0-3 3v10a3 3 0 0 0 3 3h5l8-8z"),
                    d("M12 20v-4a4 4 0 0 1 4-4h4")
                )
            )
        }

        val close: Icon by lazy { Icon(d("M6 6l12 12M18 6L6 18")) }
    }

    companion object {
        private const val COLS = 4
        private const val ROWS = 2
        private const val PAD_H = 8f
        private const val PAD_TOP = 5f
        private const val PAD_BOTTOM = 8f
        private const val GAP = 6f

        /** Dragon RGB в простое перерисовывается раз в 40 мс, Cosmos (мерцание звёзд) - раз в 33 мс */
        private const val IDLE_FRAME_MS = 40L
        private const val COSMOS_FRAME_MS = 33L
        private const val STAR_COUNT = 56

        // ---- Dragon RGB (как было) ----
        private val BG = 0xFF050506.toInt()

        // ---- Cosmos Neon ----
        private val ACCENT_CYAN = 0xFF4DE8FF.toInt()
        private val COSMOS_BLUE = 0xFF4B7BFF.toInt()
        private val COSMOS_VIOLET = 0xFFB066FF.toInt()
        private val COSMOS_PINK = 0xFFFF4DD8.toInt()
        private val COSMOS_BG_TOP = 0xFF070420.toInt()
        private val COSMOS_BG_BOTTOM = 0xFF150B3A.toInt()
        private val COSMOS_TEXT = 0xFFF2F0FF.toInt()
        private val COSMOS_TEXT_ACTIVE = 0xFF7DF9FF.toInt()

        // ---- Carbon Red ----
        private val ACCENT_RED = 0xFFFF1E2D.toInt()
        private val CARBON_BG = 0xFF050506.toInt()
        private val CARBON_TEXT = 0xFFD6D8DD.toInt()
        private val CARBON_TEXT_ACTIVE = 0xFFFF9A4D.toInt()
        private val CARBON_TEXT_PRESSED = 0xFFFFD9B0.toInt()
        private val CARBON_STEEL_TEXT = 0xFF121216.toInt()
        private val CARBON_STEEL_ACTIVE = 0xFFC8101E.toInt()
        private val CARBON_STEEL_PRESSED = 0xFF7A0710.toInt()
    }

    var listener: Listener? = null

    /** Включена ли плавающая клавиатура (подсвечивает пункт и добавляет галочку) */
    var floatingOn: Boolean = false
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    private val density = theme.density

    private val tiles = listOf(
        Tile(Item.ONE_HAND, MoreIcons.oneHand),
        Tile(Item.FLOATING, MoreIcons.floating),
        Tile(Item.THEMES, MoreIcons.themes),
        Tile(Item.PLAYER, Icons.media),
        Tile(Item.HISTORY, Icons.history),
        Tile(Item.CALCULATOR, Icons.calc),
        Tile(Item.STICKERS, MoreIcons.stickers),
        Tile(Item.CLOSE, MoreIcons.close)
    )

    /** Текущая тема; обновляется в open(), applyPrefs(), applyTheme() и при подключении к окну */
    private var kb: KbTheme = prefs.theme

    private var panelHeightPx = 0
    private var bottomInset = 0
    private var pressedTile: Tile? = null

    /** Нужно пересчитать плитки и графику тем (размер, отступ навигации или тема изменились) */
    private var layoutDirty = true
    private var tileW = 0f
    private var tileH = 0f

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val bgLeft = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgRight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val skinRect = RectF()

    // Фаска плитки в локальных координатах (0,0)-(tileW,tileH): одинакова для всех плиток
    private val keyVis = RectF()
    private val keyEdge = RectF()
    private val keyOuter = Path()
    private val keyInner = Path()

    // Cosmos
    private var cosmosBase: Shader? = null
    private var cosmosNebA: Shader? = null
    private var cosmosNebB: Shader? = null
    private var cosmosNebC: Shader? = null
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
    private val carbonFrame = Path()
    private var carbonBezel: Shader? = null
    private var carbonBlack: Shader? = null
    private var carbonSteel: Shader? = null
    private var carbonRedEdge: Shader? = null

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
    }

    // ------------------------------------------------------------------
    // Утилиты и состояние
    // ------------------------------------------------------------------

    private fun dp(v: Float) = v * density

    private fun sp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    /** Высота панели = высота области клавиш (чтобы клавиатура не прыгала) */
    fun setPanelHeight(px: Int) {
        if (panelHeightPx != px) {
            panelHeightPx = px
            requestLayout()
        }
    }

    fun open() {
        pressedTile = null
        refreshTheme()
        startLoop()
        invalidate()
    }

    fun close() {
        pressedTile = null
    }

    /** После смены настроек (шрифт, режим одной руки, тема) */
    fun applyPrefs() {
        refreshTheme()
        startLoop()
        invalidate()
    }

    /** Подхватывает prefs.theme на лету (без пересоздания меню) */
    fun applyTheme() {
        refreshTheme()
        startLoop()
        invalidate()
    }

    private fun refreshTheme() {
        val t = prefs.theme
        if (t != kb) {
            kb = t
            pressedTile = null
            layoutDirty = true
        }
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val b = if (Build.VERSION.SDK_INT >= 30) {
            insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        } else {
            @Suppress("DEPRECATION")
            insets.systemWindowInsetBottom
        }
        if (b != bottomInset) {
            bottomInset = b
            layoutDirty = true
            invalidate()
        }
        return insets
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var w = MeasureSpec.getSize(widthMeasureSpec)
        if (w <= 0) w = resources.displayMetrics.widthPixels
        val h = if (panelHeightPx > 0) panelHeightPx else dp(190f).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = w * 0.6f
        bgLeft.shader = RadialGradient(0f, h.toFloat(), r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        bgRight.shader = RadialGradient(w.toFloat(), h.toFloat(), r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        layoutDirty = true
    }

    private fun layoutTiles() {
        val padH = dp(PAD_H)
        val gap = dp(GAP)
        val availH = height - dp(PAD_TOP) - dp(PAD_BOTTOM) - bottomInset
        val tw = (width - 2 * padH - gap * (COLS - 1)) / COLS
        val th = (availH - gap * (ROWS - 1)) / ROWS
        tileW = tw
        tileH = th
        tiles.forEachIndexed { i, t ->
            val col = i % COLS
            val row = i / COLS
            val x = padH + col * (tw + gap)
            val y = dp(PAD_TOP) + row * (th + gap)
            t.rect.set(x, y, x + tw, y + th)
        }
    }

    private fun tileAt(x: Float, y: Float): Tile? {
        val hg = dp(GAP) / 2f
        for (t in tiles) {
            val r = t.rect
            if (x >= r.left - hg && x <= r.right + hg && y >= r.top - hg && y <= r.bottom + hg) return t
        }
        return null
    }

    private fun titleOf(t: Tile): String = when (t.item) {
        Item.ONE_HAND -> when (prefs.hand) {
            HandMode.LEFT -> "Слева ✓"
            HandMode.RIGHT -> "Справа ✓"
            HandMode.FULL -> "Одной рукой"
        }
        Item.FLOATING -> if (floatingOn) "Плавающая ✓" else "Плавающая"
        Item.THEMES -> "Темы"
        Item.PLAYER -> "Плеер"
        Item.HISTORY -> "История"
        Item.CALCULATOR -> "Калькулятор"
        Item.STICKERS -> "Стикеры"
        Item.CLOSE -> "Закрыть"
    }

    private fun isOn(t: Tile): Boolean = when (t.item) {
        Item.ONE_HAND -> prefs.hand != HandMode.FULL
        Item.FLOATING -> floatingOn
        else -> false
    }

    /** Стальная плитка (только Carbon): функциональная кнопка «Закрыть» */
    private fun isSteel(t: Tile): Boolean = kb == KbTheme.CARBON_RED && t.item == Item.CLOSE

    // ------------------------------------------------------------------
    // Графика тем Cosmos / Carbon (строится при смене размера или темы, не в кадре)
    // ------------------------------------------------------------------

    private fun buildThemeArt() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || tileW <= 0f || tileH <= 0f) return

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

    private fun buildKeyPaths() {
        keyVis.set(dp(1f), dp(1f), tileW - dp(1f), tileH - dp(1f))
        val big = min(dp(12f), keyVis.height() * 0.28f)
        val small = big * 0.45f
        chamfer(keyOuter, keyVis, big, small)
        keyEdge.set(keyVis)
        keyEdge.inset(dp(1.5f), dp(1.5f))
        chamfer(keyInner, keyEdge, big * 0.85f, small * 0.8f)
    }

    private fun buildCosmos(w: Float, h: Float) {
        val th = tileH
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
        cosmosKeyStroke = LinearGradient(
            0f, 0f, 0f, th,
            intArrayOf(ACCENT_CYAN, COSMOS_BLUE, COSMOS_VIOLET),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        cosmosKeyFill = LinearGradient(
            0f, 0f, 0f, th,
            0xCC0A0C3A.toInt(), 0xCC2A1066.toInt(), Shader.TileMode.CLAMP
        )
        cosmosKeyFillOn = LinearGradient(
            0f, 0f, 0f, th,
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
        val th = tileH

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
            0f, 0f, 0f, th,
            0xFF55575D.toInt(), 0xFF0C0C0E.toInt(), Shader.TileMode.CLAMP
        )
        carbonBlack = LinearGradient(
            0f, 0f, 0f, th,
            0xFF222226.toInt(), 0xFF050506.toInt(), Shader.TileMode.CLAMP
        )
        carbonSteel = LinearGradient(
            0f, 0f, 0f, th,
            intArrayOf(0xFFEDEFF2.toInt(), 0xFFA3A7AE.toInt(), 0xFFD2D5DA.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        carbonRedEdge = LinearGradient(
            0f, 0f, 0f, th,
            0x99FF1E2D.toInt(), ACCENT_RED, Shader.TileMode.CLAMP
        )
    }

    // ------------------------------------------------------------------
    // Касания
    // ------------------------------------------------------------------

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedTile = tileAt(e.x, e.y)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val p = pressedTile
                if (p != null && tileAt(e.x, e.y) !== p) {
                    pressedTile = null
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val p = pressedTile
                pressedTile = null
                invalidate()
                if (p != null && tileAt(e.x, e.y) === p) {
                    listener?.onMoreFeedback()
                    listener?.onMoreItem(p.item)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedTile = null
                invalidate()
            }
        }
        return true
    }

    // ------------------------------------------------------------------
    // Цикл анимации
    // Dragon RGB: цвет переливается, пока меню видно. Cosmos: мерцание звёзд (~30 кадров/с).
    // Carbon: статичен, перерисовывается только при касаниях.
    // ------------------------------------------------------------------

    private var running = false
    private var lastInvalidate = 0L

    private fun animated(): Boolean = kb != KbTheme.CARBON_RED

    private val frame = object : Runnable {
        override fun run() {
            if (isAttachedToWindow && visibility == VISIBLE && windowVisibility == VISIBLE && animated()) {
                val now = SystemClock.uptimeMillis()
                val interval = if (kb == KbTheme.DRAGON_RGB) IDLE_FRAME_MS else COSMOS_FRAME_MS
                if (pressedTile != null || now - lastInvalidate >= interval) {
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
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------
    // Отрисовка
    // ------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        theme.tick()
        if (layoutDirty) {
            layoutTiles()
            buildThemeArt()
            layoutDirty = false
        }

        when (kb) {
            KbTheme.DRAGON_RGB -> drawDragon(c)
            KbTheme.COSMOS_NEON -> {
                drawCosmosBackground(c)
                textPaint.typeface = theme.typeface
                for (t in tiles) drawThemedTile(c, t)
            }
            KbTheme.CARBON_RED -> {
                drawCarbonBackground(c)
                textPaint.typeface = theme.typeface
                for (t in tiles) drawThemedTile(c, t)
            }
        }
    }

    // ---- Dragon RGB (как было) ----

    private fun drawDragon(c: Canvas) {
        val g = theme.glow

        // Фон с боковым свечением, как у клавиатуры
        c.drawColor(BG)
        val f = PorterDuffColorFilter(g.color, PorterDuff.Mode.SRC_IN)
        val a = (0.16f * g.intensity * 255f).toInt()
        bgLeft.colorFilter = f
        bgLeft.alpha = a
        bgRight.colorFilter = f
        bgRight.alpha = a
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgLeft)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgRight)

        val cText = ColorUtils.blendARGB(g.color, Color.WHITE, 0.12f)
        val cActive = ColorUtils.blendARGB(g.color, Color.WHITE, 0.62f)
        textPaint.typeface = theme.typeface

        for (t in tiles) drawDragonTile(c, t, g, cText, cActive)
    }

    private fun drawDragonTile(c: Canvas, t: Tile, g: GlowEngine, cText: Int, cActive: Int) {
        val pressed = t === pressedTile
        val on = isOn(t)
        val r = t.rect
        val skin = theme.skin

        c.save()
        if (pressed) c.scale(0.95f, 0.95f, r.centerX(), r.centerY())

        skinRect.set(r)
        val hB = min(dp(12f), r.width() * 0.2f)
        val vB = min(dp(12f), r.height() * 0.32f)
        skin.keyBase.draw(c, skinRect, hB, vB, hB, vB, basePaint)
        glowPaint.colorFilter = g.filter
        glowPaint.alpha = if (pressed || on) 255 else g.glowAlpha
        skin.keyGlow.draw(c, skinRect, hB, vB, hB, vB, glowPaint)

        val color = when {
            pressed -> Color.WHITE
            on -> cActive
            else -> cText
        }
        drawContent(c, t, r.centerX(), r.centerY(), r.width(), r.height(), color)

        c.restore()
    }

    // ---- Cosmos Neon ----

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

    // ---- Carbon Red ----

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

    // ---- Плитки Cosmos / Carbon (рисуются в локальных координатах плитки) ----

    private fun drawThemedTile(c: Canvas, t: Tile) {
        val pressed = t === pressedTile
        val on = isOn(t)
        val steel = isSteel(t)
        val r = t.rect

        c.save()
        c.translate(r.left, r.top)
        if (pressed) c.scale(0.95f, 0.95f, r.width() / 2f, r.height() / 2f)

        val color: Int
        if (kb == KbTheme.COSMOS_NEON) {
            drawCosmosKey(c, pressed, on)
            color = when {
                pressed -> Color.WHITE
                on -> COSMOS_TEXT_ACTIVE
                else -> COSMOS_TEXT
            }
        } else {
            drawCarbonKey(c, pressed, on, steel)
            color = when {
                steel -> if (pressed) CARBON_STEEL_PRESSED else if (on) CARBON_STEEL_ACTIVE else CARBON_STEEL_TEXT
                pressed -> CARBON_TEXT_PRESSED
                on -> CARBON_TEXT_ACTIVE
                else -> CARBON_TEXT
            }
        }

        drawContent(c, t, r.width() / 2f, r.height() / 2f, r.width(), r.height(), color)
        c.restore()
    }

    /** Cosmos: тёмное стекло, неоновая обводка циан -> фиолет, фаски и «схемные» точки по углам */
    private fun drawCosmosKey(c: Canvas, pressed: Boolean, on: Boolean) {
        val v = keyVis

        fillPaint.shader = if (pressed || on) cosmosKeyFillOn else cosmosKeyFill
        fillPaint.alpha = 255
        c.drawPath(keyInner, fillPaint)
        fillPaint.shader = null

        if (pressed || on) {
            strokePath(c, keyOuter, null, ACCENT_CYAN, dp(8f), if (pressed) 0x30 else 0x20)
            strokePath(c, keyOuter, null, ACCENT_CYAN, dp(4.5f), if (pressed) 0x55 else 0x38)
        } else {
            strokePath(c, keyOuter, cosmosKeyStroke, ACCENT_CYAN, dp(4f), 0x28)
        }
        strokePath(c, keyOuter, cosmosKeyStroke, ACCENT_CYAN, dp(1.6f), 255)

        fillPaint.color = ACCENT_CYAN
        c.drawCircle(v.right - dp(6f), v.top + dp(3.6f), dp(1.3f), fillPaint)
        fillPaint.color = COSMOS_VIOLET
        c.drawCircle(v.left + dp(6f), v.bottom - dp(3.6f), dp(1.3f), fillPaint)
    }

    /** Carbon: чёрная плитка со стальной фаской и красной кромкой; «Закрыть» - стальная */
    private fun drawCarbonKey(c: Canvas, pressed: Boolean, on: Boolean, steel: Boolean) {
        val v = keyVis

        fillPaint.shader = carbonBezel
        fillPaint.alpha = 255
        c.drawPath(keyOuter, fillPaint)

        fillPaint.shader = if (steel) carbonSteel else carbonBlack
        fillPaint.alpha = 255
        c.drawPath(keyInner, fillPaint)

        fillPaint.shader = null
        if (pressed || on) {
            fillPaint.color = if (pressed) 0x66FF1E2D else 0x38FF1E2D
            c.drawPath(keyInner, fillPaint)
            strokePath(c, keyOuter, null, ACCENT_RED, dp(8f), if (pressed) 0x30 else 0x1C)
            strokePath(c, keyOuter, null, ACCENT_RED, dp(4.5f), if (pressed) 0x55 else 0x30)
        }
        strokePath(c, keyOuter, carbonRedEdge, ACCENT_RED, dp(1.3f), 255)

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

    // ---- Содержимое плитки (общее для всех тем) ----

    /** Иконка + подпись по центру плитки; cx, cy, w, h - в текущей системе координат холста */
    private fun drawContent(c: Canvas, t: Tile, cx: Float, cy: Float, w: Float, h: Float, color: Int) {
        val iconSize = min(dp(30f), h * 0.42f)
        val title = titleOf(t)
        var size = sp(12f)
        textPaint.textSize = size
        val maxW = w - dp(10f)
        while (textPaint.measureText(title) > maxW && size > sp(9f)) {
            size -= sp(0.5f)
            textPaint.textSize = size
        }
        val fm = textPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val gap = dp(6f)
        val total = iconSize + gap + textH
        val top = cy - total / 2f

        drawIcon(c, t.icon, cx, top + iconSize / 2f, iconSize, color)

        textPaint.color = color
        val baseline = top + iconSize + gap - fm.ascent
        c.drawText(title, cx, baseline, textPaint)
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
}
