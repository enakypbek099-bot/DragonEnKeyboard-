package com.dragon.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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
import kotlin.math.min

/**
 * Меню «...» (как в Samsung Keyboard): сетка дополнительных режимов.
 * Заменяет область клавиш, верхняя панель с драконом остаётся.
 *
 *   [Одной рукой] [Плавающая] [Темы]      [Плеер]
 *   [История]     [Калькулятор] [Стикеры] [Закрыть]
 *
 * Рисуется на Canvas теми же картинками клавиш и той же RGB-подсветкой, что и KeyboardView.
 *
 * Подключение в DragonImeService:
 *   Показ:   keyboard.setShowKeys(false); more.setPanelHeight(keyboard.keysAreaHeightPx()); more.open()
 *   Скрытие: more.close(); keyboard.setShowKeys(true)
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
        private const val IDLE_FRAME_MS = 40L
        private val BG = 0xFF050506.toInt()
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

    private var panelHeightPx = 0
    private var bottomInset = 0
    private var pressedTile: Tile? = null

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val bgLeft = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgRight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val skinRect = RectF()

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
        startLoop()
        invalidate()
    }

    fun close() {
        pressedTile = null
    }

    /** После смены настроек (шрифт, режим одной руки) */
    fun applyPrefs() {
        invalidate()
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
    }

    private fun layoutTiles() {
        val padH = dp(PAD_H)
        val gap = dp(GAP)
        val availH = height - dp(PAD_TOP) - dp(PAD_BOTTOM) - bottomInset
        val tw = (width - 2 * padH - gap * (COLS - 1)) / COLS
        val th = (availH - gap * (ROWS - 1)) / ROWS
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
    // Цикл анимации (RGB переливается, пока меню видно)
    // ------------------------------------------------------------------

    private var running = false
    private var lastInvalidate = 0L

    private val frame = object : Runnable {
        override fun run() {
            if (isAttachedToWindow && visibility == VISIBLE && windowVisibility == VISIBLE) {
                val now = SystemClock.uptimeMillis()
                if (pressedTile != null || now - lastInvalidate >= IDLE_FRAME_MS) {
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
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------
    // Отрисовка
    // ------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        theme.tick()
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

        layoutTiles()

        val cText = ColorUtils.blendARGB(g.color, Color.WHITE, 0.12f)
        val cActive = ColorUtils.blendARGB(g.color, Color.WHITE, 0.62f)
        textPaint.typeface = theme.typeface

        for (t in tiles) drawTile(c, t, g, cText, cActive)
    }

    private fun drawTile(c: Canvas, t: Tile, g: GlowEngine, cText: Int, cActive: Int) {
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

        // Иконка + подпись по центру плитки
        val iconSize = min(dp(30f), r.height() * 0.42f)
        val title = titleOf(t)
        var size = sp(12f)
        textPaint.textSize = size
        val maxW = r.width() - dp(10f)
        while (textPaint.measureText(title) > maxW && size > sp(9f)) {
            size -= sp(0.5f)
            textPaint.textSize = size
        }
        val fm = textPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val gap = dp(6f)
        val total = iconSize + gap + textH
        val top = r.centerY() - total / 2f

        drawIcon(c, t.icon, r.centerX(), top + iconSize / 2f, iconSize, color)

        textPaint.color = color
        val baseline = top + iconSize + gap - fm.ascent
        c.drawText(title, r.centerX(), baseline, textPaint)

        c.restore()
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
