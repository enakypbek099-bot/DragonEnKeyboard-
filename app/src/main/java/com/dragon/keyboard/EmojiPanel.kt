package com.dragon.keyboard

import android.content.Context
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

/**
 * Панель смайлов (замена области клавиш, верхняя панель с драконом остаётся).
 *
 * Верхняя полоса вкладок (Недавние, смайлы, Стикеры, Мои, в конце Символы), прокручиваемая
 * чистая сетка без рамок вокруг ячеек и нижний ряд: [АБВ] [＋ в «Мои» / ＋ стикер] [стереть]. Всё рисуется на Canvas, как KeyboardView,
 * и использует тот же DragonTheme (картинки kb_u*, RGB-подсветка, шрифт).
 *
 * Подключение в DragonImeService:
 *   val emoji = EmojiPanel(this, prefs, keyboardView.theme)
 *   emoji.listener = ...
 *   Показ:   keyboardView.setShowKeys(false); emoji.setPanelHeight(keyboardView.keysAreaHeightPx()); emoji.open()
 *   Скрытие: emoji.close(); keyboardView.setShowKeys(true)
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

        private const val TEXT_ABC = "АБВ"
        private const val TEXT_ADD = "＋ в «Мои»"
        private const val TEXT_ADD_STICKER = "＋ стикер"
        private const val TOAST_STICKER_FAIL = "Введите до ${Prefs.MAX_STICKER_LEN} символов"
        private const val TOAST_STICKER_ADDED = "Стикер добавлен ✓"
        private const val TOAST_STICKER_REMOVED = "Стикер удалён"
        private const val TOAST_ADD_FAIL = "Введите до ${Prefs.MAX_MINE_LEN} символов"
        private const val TOAST_ADDED = "Добавлено в «Мои» ✓"
        private const val TOAST_REMOVED = "Удалено из «Мои»"

        private val BG = 0xFF050506.toInt()
        private val KEY_TEXT = 0xFFD0D2D8.toInt()
        private val CELL_TEXT = 0xFFDFE2E8.toInt()
        private val TAB_IDLE = 0xCCAEB2BA.toInt()
        private val CELL_PRESSED = 0x2EFFFFFF
        private val CELL_CHIP = 0x14FFFFFF
        private val HINT_TEXT = 0x99AEB2BA.toInt()
        private val STRIP_TOP = 0xFF0B0B0E.toInt()
        private val STRIP_BOTTOM = 0xFF050506.toInt()

        private val KEY_WEIGHTS = floatArrayOf(1.2f, 3f, 1.2f)
    }

    var listener: Listener? = null

    private val density = theme.density
    private val handler = Handler(Looper.getMainLooper())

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
    // Краски
    // ------------------------------------------------------------------

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val bgLeft = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgRight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG)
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

    /** Вызывать при показе панели: обновляет списки и прокручивает вверх */
    fun open() {
        selectTab(currentTab)
        startLoop()
    }

    /** Вызывать при скрытии панели */
    fun close() {
        cancelTouch()
    }

    /** После смены настроек (высота клавиш, шрифт) */
    fun applyPrefs() {
        requestLayout()
        relayout()
        invalidate()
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

        // Шейдеры полосы вкладок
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

        rebuildGrid()
        ensureTabVisible()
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
    // Цикл анимации (RGB-подсветка меняется постоянно)
    // ------------------------------------------------------------------

    private var running = false

    private val frame = object : Runnable {
        override fun run() {
            if (isAttachedToWindow && visibility == VISIBLE && windowVisibility == VISIBLE) {
                invalidate()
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
        cancelTouch()
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------
    // Отрисовка
    // ------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        theme.tick()
        if (gridScroller.computeScrollOffset()) {
            gridScrollY = gridScroller.currY.toFloat().coerceIn(0f, maxGridScroll())
        }
        if (tabScroller.computeScrollOffset()) {
            tabScrollX = tabScroller.currX.toFloat().coerceIn(0f, maxTabScroll())
        }
        val g = theme.glow

        drawBackground(c, g)
        drawTabs(c, g)
        drawGrid(c)
        drawKeys(c, g)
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

    private fun drawTabs(c: Canvas, g: GlowEngine) {
        if (stripRect.width() <= 0f) return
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
                fillPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, if (active) 13 else 26)
                c.drawRoundRect(tabRect, dp(6f), dp(6f), fillPaint)
            }
            if (active) {
                // inset-подчёркивание цветом подсветки
                fillPaint.color = g.color
                c.drawRect(tabRect.left + dp(3f), tabRect.bottom - dp(2f), tabRect.right - dp(3f), tabRect.bottom, fillPaint)
            }
            val color = if (active) g.color else TAB_IDLE
            drawIcon(c, tabIcons[i], tabRect.centerX(), tabRect.centerY(), dp(19f), 1.8f, color)
        }
        c.restore()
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
        p.color = CELL_TEXT
        p.clearShadowLayer()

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
                    fillPaint.color = CELL_PRESSED
                    c.drawRoundRect(cellRect, radius, radius, fillPaint)
                } else if (gridMode != GridMode.EMOJI) {
                    fillPaint.color = CELL_CHIP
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
        textPaint.color = HINT_TEXT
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

            c.save()
            if (pressed) c.scale(0.94f, 0.94f, r.centerX(), r.centerY())

            // Рамка выходит за пределы клавиши (inset: -3px -2px в эталоне)
            skinRect.set(r)
            skinRect.inset(-dp(2f), -dp(3f))
            val hB = KeySkin.borderFor(r.width(), density)
            val vB = min(dp(12f), skinRect.height() * 0.32f)

            skin.keyBase.draw(c, skinRect, hB, vB, hB, vB, basePaint)
            glowPaint.colorFilter = g.filter
            glowPaint.alpha = if (pressed) 255 else g.glowAlpha
            skin.keyGlow.draw(c, skinRect, hB, vB, hB, vB, glowPaint)

            val color = if (pressed) Color.WHITE else KEY_TEXT
            if (pressed) {
                textPaint.setShadowLayer(dp(17f), 0f, 0f, g.color)
            } else {
                textPaint.setShadowLayer(dp(3f), 0f, dp(1f), Color.BLACK)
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
