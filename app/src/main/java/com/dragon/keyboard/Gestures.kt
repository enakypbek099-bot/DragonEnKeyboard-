package com.dragon.keyboard

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.max

/**
 * Обработка касаний по клавишам:
 *  - обычное нажатие (символ вставляется при отпускании пальца);
 *  - Backspace: одно удаление при касании + автоповтор при удержании
 *    (удаление происходит ТОЛЬКО здесь, KeyboardView.activate() его не делает,
 *    поэтому двойного удаления нет);
 *  - долгое нажатие: всплывающее окно с казахскими буквами и выбор сдвигом пальца
 *    (slide-to-select, палец не отрывается);
 *  - свайп-ввод: неоновый след + поиск слова в словаре;
 *  - второй палец: быстрое нажатие (печать двумя большими пальцами).
 */
class KeyGestures(private val view: KeyboardView) {

    private companion object {
        const val LONG_PRESS_MS = 430L
        const val REPEAT_DELAY_MS = 380L
        const val REPEAT_INTERVAL_MS = 55L
        const val SWIPE_START_DP = 26f
        const val SLOP_DP = 10f
        const val MIN_SWIPE_KEYS = 3
        const val NONE = -1
    }

    // Prefs кэшируется системой по имени файла, поэтому второй экземпляр видит те же значения
    private val prefs = Prefs(view.context)
    private val handler = Handler(Looper.getMainLooper())
    private val density = view.resources.displayMetrics.density
    private val slop = max(ViewConfiguration.get(view.context).scaledTouchSlop.toFloat(), SLOP_DP * density)
    private val swipeStart = SWIPE_START_DP * density

    // Состояние текущего жеста
    private var activeId = NONE
    private var downCell: KeyboardView.KeyCell? = null
    private var downX = 0f
    private var downY = 0f
    private var swiping = false
    private var longHandled = false
    private var ignoring = false
    private val path = ArrayList<String>()

    // ------------------------------------------------------------------
    // Таймеры
    // ------------------------------------------------------------------

    private val longPress = Runnable {
        val cell = downCell ?: return@Runnable
        if (activeId == NONE || swiping || ignoring) return@Runnable
        if (view.showPopup(cell)) {
            longHandled = true
            view.pressedCell = null
        }
    }

    private val repeatTick = object : Runnable {
        override fun run() {
            view.listener?.onBackspace()
            view.listener?.onKeyFeedback()
            handler.postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    private val repeatStart = Runnable { repeatTick.run() }

    private fun stopTimers() {
        handler.removeCallbacks(longPress)
        handler.removeCallbacks(repeatStart)
        handler.removeCallbacks(repeatTick)
    }

    private fun stopRepeat() {
        handler.removeCallbacks(repeatStart)
        handler.removeCallbacks(repeatTick)
    }

    private fun reset() {
        activeId = NONE
        downCell = null
        swiping = false
        longHandled = false
        ignoring = false
        path.clear()
    }

    // ------------------------------------------------------------------
    // Вход
    // ------------------------------------------------------------------

    fun onTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(e)
            MotionEvent.ACTION_POINTER_DOWN -> onSecondaryDown(e)
            MotionEvent.ACTION_MOVE -> onMove(e)
            MotionEvent.ACTION_UP -> onUp()
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.getPointerId(e.actionIndex) == activeId) onUp()
            }
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    /** Полная отмена жеста (смена панели, скрытие клавиатуры и т.д.) */
    fun cancel() {
        stopTimers()
        view.pressedCell = null
        view.trailClear()
        view.dismissPopup()
        reset()
    }

    // ------------------------------------------------------------------
    // Касание
    // ------------------------------------------------------------------

    private fun onDown(e: MotionEvent) {
        stopTimers()
        reset()
        activeId = e.getPointerId(0)
        val x = e.x
        val y = e.y

        // Если открыто окно казахских букв, это касание выбирает вариант или закрывает окно
        val popup = view.popup
        if (popup != null) {
            val idx = popup.optionRects.indexOfFirst { it.contains(x, y) }
            if (idx >= 0) view.commitPopupOption(idx) else view.dismissPopup()
            ignoring = true
            return
        }

        val cell = view.cellAt(x, y)
        if (cell == null) {
            ignoring = true
            return
        }

        downCell = cell
        downX = x
        downY = y
        view.pressedCell = cell
        view.pressFx(cell, x, y)

        when {
            cell.spec.type == KeyType.BACKSPACE -> {
                view.listener?.onKeyFeedback()
                view.listener?.onBackspace()
                handler.postDelayed(repeatStart, REPEAT_DELAY_MS)
            }
            cell.spec.alts.isNotEmpty() -> handler.postDelayed(longPress, LONG_PRESS_MS)
        }

        if (cell.spec.swipeable) path.add(cell.spec.base)
    }

    /** Второй палец: мгновенное нажатие, чтобы не терять символы при быстром наборе двумя руками */
    private fun onSecondaryDown(e: MotionEvent) {
        if (view.popup != null) return
        val i = e.actionIndex
        val x = e.getX(i)
        val y = e.getY(i)
        val cell = view.cellAt(x, y) ?: return
        view.pressFx(cell, x, y)
        if (cell.spec.type == KeyType.BACKSPACE) {
            view.listener?.onKeyFeedback()
            view.listener?.onBackspace()
        } else {
            view.activate(cell)
        }
    }

    // ------------------------------------------------------------------
    // Движение
    // ------------------------------------------------------------------

    private fun onMove(e: MotionEvent) {
        if (ignoring || activeId == NONE) return
        val i = e.findPointerIndex(activeId)
        if (i < 0) return
        val x = e.getX(i)
        val y = e.getY(i)
        val dc = downCell ?: return

        // Выбор буквы в окне сдвигом пальца
        if (view.popup != null) {
            view.popupSelect(view.popupIndexAt(x, y))
            return
        }

        val dist = hypot(x - downX, y - downY)
        if (dist > slop) handler.removeCallbacks(longPress)

        // Backspace: если палец ушёл с клавиши, автоповтор прекращается
        if (dc.spec.type == KeyType.BACKSPACE) {
            if (view.cellAt(x, y) !== dc) stopRepeat()
            return
        }

        if (!prefs.swipeInput || !dc.spec.swipeable) return

        if (!swiping && dist > swipeStart) {
            swiping = true
            handler.removeCallbacks(longPress)
            view.pressedCell = null
            view.trailAdd(downX, downY)
        }

        if (swiping) {
            view.trailAdd(x, y)
            val c = view.cellAt(x, y)
            if (c != null && c.spec.swipeable) {
                val b = c.spec.base
                if (path.isEmpty() || path[path.lastIndex] != b) path.add(b)
                view.flash(c)
            }
        }
    }

    // ------------------------------------------------------------------
    // Отпускание
    // ------------------------------------------------------------------

    private fun onUp() {
        stopTimers()
        if (ignoring) {
            reset()
            return
        }
        val dc = downCell
        view.pressedCell = null
        view.trailClear()

        if (dc == null) {
            reset()
            return
        }

        // Окно казахских букв: выбранный вариант вставляется, иначе окно остаётся открытым
        if (longHandled || view.popup != null) {
            val sel = view.popup?.selected ?: -1
            if (sel >= 0) view.commitPopupOption(sel)
            reset()
            return
        }

        if (swiping && prefs.swipeInput && path.size >= MIN_SWIPE_KEYS) {
            commitSwipe()
            reset()
            return
        }

        if (dc.spec.type != KeyType.BACKSPACE) view.activate(dc)
        reset()
    }

    private fun commitSwipe() {
        val word = SwipeDictionary.decode(view.lang, path)
        var out = word ?: path.joinToString("")
        if (view.isUpper && out.isNotEmpty()) {
            out = out.replaceFirstChar { it.uppercase() }
        }
        view.listener?.onKeyFeedback()
        view.listener?.onCommitText("$out ")
        view.afterCommit()
        view.listener?.onToast(if (word != null) "Свайп: $word" else "Свайп: слова нет в словаре")
    }
}
