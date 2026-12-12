package com.dragon.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.widget.OverScroller
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Панели под верхней тулбарой (заменяют область клавиш, как EmojiPanel):
 *  - MEDIA    плеер: предыдущий / пауза-play / следующий (AudioManager.dispatchMediaKeyEvent);
 *  - CLIP     буфер обмена в стиле Samsung: карточки в 2 колонки (до Prefs.MAX_CLIPS записей) с крестиком,
 *             автосохранение скопированного (Prefs.autoSaveClips), кнопки Копировать / Вставить / Сохранить;
 *  - HISTORY  журнал отправленных сообщений (Prefs.history);
 *  - REPEAT   отправка текста из поля N раз (Prefs.repeatCount), открывается из журнала;
 *  - SETTINGS шрифт, одна рука, звук, вибро, FX, свайп, ряд цифр, высота клавиш.
 *
 * Всё рисуется на Canvas тем же DragonTheme (RGB-подсветка, шрифт, картинки kb_u*).
 * Верх панели (заголовок и главные кнопки) неподвижен, ниже прокручиваемый список.
 * Внизу ряд клавиш: [АБВ] [пробел] [стереть].
 *
 * Подключение в DragonImeService:
 *   val panels = Panels(this, prefs, keyboardView.theme)
 *   panels.listener = ...
 *   Показ:   keyboardView.setShowKeys(false); keyboardView.activePanel = button
 *            panels.setPanelHeight(keyboardView.keysAreaHeightPx()); panels.open(mode)
 *   Скрытие: panels.close(); keyboardView.setShowKeys(true); keyboardView.activePanel = null
 *   Какую панель открыть по кнопке: Panels.modeFor(TopButton.MEDIA) и т.д. (CALC и LANG дают null).
 *
 * Высота панели берётся из setPanelHeight() и во время открытия не меняется: смена высоты клавиш
 * или ряда цифр в настройках применяется к клавиатуре сразу (через onSettingsChanged),
 * а размер самой панели обновится при следующем открытии.
 */
class Panels(
    context: Context,
    private val prefs: Prefs,
    private val theme: DragonTheme
) : View(context) {

    enum class Mode { MEDIA, CLIP, HISTORY, REPEAT, SETTINGS }

    interface Listener {
        /** Вставить текст в поле ввода (шаблон буфера, сообщение журнала, текст из системного буфера) */
        fun onPanelInsert(text: String)

        /** Одно стирание (вызывается повторно при удержании) */
        fun onPanelBackspace()

        /** Кнопка АБВ: закрыть панель и вернуть клавиши */
        fun onPanelClose()

        /** Весь текст поля ввода (или выделенный). Пустая строка, если поле пустое */
        fun fieldText(): String

        /** Отправить [text] подряд [count] раз (вставка + действие «Отправить»), реализует сервис */
        fun onRepeatSend(text: String, count: Int)

        /** Изменилась настройка в Prefs: сервис вызывает keyboardView.applyPrefs() / emoji.applyPrefs() */
        fun onSettingsChanged()

        fun onKeyFeedback()
        fun onToast(message: String)
    }

    companion object {
        /** Какая панель соответствует кнопке верхней тулбары (CALC и LANG панелей не имеют) */
        fun modeFor(b: TopButton): Mode? = when (b) {
            TopButton.MEDIA -> Mode.MEDIA
            TopButton.CLIP -> Mode.CLIP
            TopButton.HISTORY -> Mode.HISTORY
            TopButton.SETTINGS -> Mode.SETTINGS
            else -> null
        }

        private const val PAD_H = 8f
        private const val PAD_TOP = 3f
        private const val PAD_BOTTOM = 8f
        private const val BOTTOM_GAP = 7f
        private const val MIN_BODY = 90f
        private const val DEFAULT_HEIGHT = 260f
        private const val HEADER_RESERVE = 100f

        private const val ROW_GAP = 5f
        private const val CELL_GAP = 4f
        private const val DEL_W = 40f
        private const val CHAMFER = 6f
        private const val KEY_GAP = 3f
        private const val NOTE_LINE = 17f
        private const val CARD_LINE = 17f
        private const val CARD_MIN_H = 54f
        private const val CARD_MAX_LINES = 3
        private const val CARD_RADIUS = 12f
        private const val CARD_CORNER = 36f

        private const val H_TITLE = 30f
        private const val H_SECTION = 24f
        private const val H_BUTTON = 38f
        private const val H_ACCENT = 42f
        private const val H_BIG = 62f
        private const val H_ITEM = 38f
        private const val H_TOGGLE = 40f
        private const val H_SLIDER = 56f

        private const val REPEAT_DELAY_MS = 380L
        private const val REPEAT_INTERVAL_MS = 55L
        private const val STATUS_REFRESH_MS = 450L

        private const val TEXT_ABC = "АБВ"
        private const val TEXT_SPACE = "пробел"

        private val BG = 0xFF050506.toInt()
        private val KEY_TEXT = 0xFFD0D2D8.toInt()
        private val CELL_TEXT = 0xFFDFE2E8.toInt()
        private val DIM_TEXT = 0xFF8E929B.toInt()
        private val NOTE_TEXT = 0xCCAEB2BA.toInt()
        private val PLATE_TOP = 0xFF14151A.toInt()
        private val PLATE_BOTTOM = 0xFF08080A.toInt()
        private val PLATE_TOP_PRESSED = 0xFF2A2C33.toInt()
        private val PLATE_BOTTOM_PRESSED = 0xFF101114.toInt()
        private val PLATE_EDGE = 0x26FFFFFF
        private val GROOVE = 0xFF0C0C0F.toInt()
        private val CARD_FILL = 0xFF14151A.toInt()
        private val CARD_FILL_PRESSED = 0xFF2A2C33.toInt()

        /** Последний текст, уже учтённый автосохранением: удалённая запись не возвращается при повторном открытии */
        private var lastSynced: String? = null

        private val KEY_WEIGHTS = floatArrayOf(1.2f, 3f, 1.2f)

        private fun path(d: String): Path = PathParser.createPathFromPathData(d)

        private val ICON_PREV: Icon by lazy {
            Icon(path("M6 5v14M19 5L9 12l10 7z"), path("M19 5L9 12l10 7z"))
        }
        private val ICON_PLAY_PAUSE: Icon by lazy {
            Icon(path("M3 5l10 7-10 7zM17 5v14M21 5v14"), path("M3 5l10 7-10 7z"))
        }
        private val ICON_NEXT: Icon by lazy {
            Icon(path("M18 5v14M5 5l10 7-10 7z"), path("M5 5l10 7-10 7z"))
        }
        private val ICON_CLOSE: Icon by lazy { Icon(path("M6 6l12 12M18 6L6 18")) }
    }

    var listener: Listener? = null

    /** Текущая панель */
    var mode: Mode = Mode.MEDIA
        private set

    // ------------------------------------------------------------------
    // Модель содержимого
    // ------------------------------------------------------------------

    private enum class Kind { TITLE, SECTION, NOTE, BUTTON, ACCENT, BIG, ITEM, DELETE, TOGGLE, SLIDER, CARD }

    private enum class Zone { NONE, HEADER, BODY, KEY, SLIDER }

    private class Cell(
        val kind: Kind,
        var label: String = "",
        val weight: Float = 1f,
        val fixedDp: Float = 0f,
        val icon: Icon? = null,
        val active: Boolean = false,
        val fontIndex: Int = -1,
        val action: (() -> Unit)? = null,
        val onCorner: (() -> Unit)? = null
    ) {
        val rect = RectF()
        var lines: List<String> = emptyList()
        var checked = false
        var min = 0
        var max = 0
        var step = 1
        var value = 0
        var onValue: ((Int) -> Unit)? = null
    }

    private class Row(val cells: List<Cell>) {
        var top = 0f
        var height = 0f
    }

    private var headerRows: List<Row> = emptyList()
    private var bodyRows: List<Row> = emptyList()
    private var repeatGo: Cell? = null

    // ------------------------------------------------------------------
    // Геометрия
    // ------------------------------------------------------------------

    private val density = theme.density
    private val handler = Handler(Looper.getMainLooper())

    private var panelHeightPx = 0
    private var bottomInset = 0

    private val bodyRect = RectF()
    private val keyRects = Array(3) { RectF() }
    private val skinRect = RectF()
    private var bodyContentH = 0f
    private var scrollY = 0f

    private val platePath = Path()
    private val shaderMatrix = Matrix()
    private val plateShader = LinearGradient(0f, 0f, 0f, 1f, PLATE_TOP, PLATE_BOTTOM, Shader.TileMode.CLAMP)
    private val plateShaderPressed =
        LinearGradient(0f, 0f, 0f, 1f, PLATE_TOP_PRESSED, PLATE_BOTTOM_PRESSED, Shader.TileMode.CLAMP)

    private val fontFaces: Array<Typeface> by lazy { Array(Fonts.ALL.size) { Fonts.typeface(it) } }

    // ------------------------------------------------------------------
    // Краски
    // ------------------------------------------------------------------

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val bgLeft = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgRight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // ------------------------------------------------------------------
    // Касания
    // ------------------------------------------------------------------

    private val scroller = OverScroller(context)
    private val cfg = ViewConfiguration.get(context)
    private val touchSlop = cfg.scaledTouchSlop
    private val minFling = cfg.scaledMinimumFlingVelocity
    private val maxFling = cfg.scaledMaximumFlingVelocity

    private var velocity: VelocityTracker? = null
    private var zone = Zone.NONE
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var scrolling = false
    private var pressedCell: Cell? = null
    private var sliderCell: Cell? = null
    private var keyIndex = -1
    private var pressedKey = -1
    private var cornerHit = false

    private val backRepeat = object : Runnable {
        override fun run() {
            listener?.onKeyFeedback()
            listener?.onPanelBackspace()
            handler.postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    private val statusRefresh = Runnable {
        if (mode == Mode.MEDIA) rebuild()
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

    /** Показать панель [m]: содержимое строится заново, прокрутка в начало */
    fun open(m: Mode) {
        mode = m
        scroller.forceFinished(true)
        scrollY = 0f
        cancelTouch()
        if (m == Mode.CLIP) syncClipboard()
        rebuild()
        startLoop()
    }

    /** Вызывать при скрытии панели */
    fun close() {
        handler.removeCallbacks(statusRefresh)
        cancelTouch()
    }

    /** После смены настроек извне (шрифт, высота клавиш) */
    fun applyPrefs() {
        requestLayout()
        rebuild()
    }

    // ------------------------------------------------------------------
    // Размеры
    // ------------------------------------------------------------------

    private fun dp(v: Float) = v * density

    private fun sp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private fun keyHeightPx() = dp(prefs.keyHeightDp.toFloat())

    private fun fixedPartsPx(): Float =
        dp(PAD_TOP + BOTTOM_GAP + PAD_BOTTOM + HEADER_RESERVE) + keyHeightPx() + bottomInset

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
        val minH = fixedPartsPx() + dp(MIN_BODY)
        val want = if (panelHeightPx > 0) panelHeightPx.toFloat() else max(minH, dp(DEFAULT_HEIGHT))
        setMeasuredDimension(w, max(want, minH).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = w * 0.6f
        bgLeft.shader = RadialGradient(0f, h.toFloat(), r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        bgRight.shader = RadialGradient(w.toFloat(), h.toFloat(), r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        relayout()
    }

    // ------------------------------------------------------------------
    // Построение содержимого
    // ------------------------------------------------------------------

    private fun row(vararg c: Cell) = Row(c.toList())

    private fun title(t: String) = Cell(Kind.TITLE, t)

    private fun section(t: String) = Cell(Kind.SECTION, t)

    private fun note(t: String) = Cell(Kind.NOTE, t)

    private fun button(
        label: String,
        weight: Float = 1f,
        active: Boolean = false,
        fontIndex: Int = -1,
        action: () -> Unit
    ) = Cell(Kind.BUTTON, label, weight = weight, active = active, fontIndex = fontIndex, action = action)

    private fun accent(label: String, action: () -> Unit) = Cell(Kind.ACCENT, label, action = action)

    private fun big(icon: Icon, action: () -> Unit) = Cell(Kind.BIG, icon = icon, action = action)

    private fun item(text: String, action: () -> Unit) =
        Cell(Kind.ITEM, text.replace("\r", "").replace('\n', ' '), action = action)

    /** Карточка буфера: тап вставляет, крестик в углу удаляет */
    private fun card(text: String, action: () -> Unit, onCorner: () -> Unit) =
        Cell(Kind.CARD, text.replace("\r", "").replace('\n', ' '), action = action, onCorner = onCorner)

    private fun delete(action: () -> Unit) =
        Cell(Kind.DELETE, fixedDp = DEL_W, icon = ICON_CLOSE, action = action)

    private fun toggle(label: String, checked: Boolean, action: () -> Unit): Cell =
        Cell(Kind.TOGGLE, label, action = action).also { it.checked = checked }

    private fun slider(label: String, min: Int, max: Int, step: Int, value: Int, onValue: (Int) -> Unit): Cell =
        Cell(Kind.SLIDER, label).also {
            it.min = min
            it.max = max
            it.step = step
            it.value = value
            it.onValue = onValue
        }

    private fun rebuild() {
        val h = ArrayList<Row>()
        val b = ArrayList<Row>()
        repeatGo = null
        when (mode) {
            Mode.MEDIA -> buildMedia(h, b)
            Mode.CLIP -> buildClip(h, b)
            Mode.HISTORY -> buildHistory(h, b)
            Mode.REPEAT -> buildRepeat(h, b)
            Mode.SETTINGS -> buildSettings(h, b)
        }
        headerRows = h
        bodyRows = b
        relayout()
        invalidate()
    }

    private fun buildMedia(h: MutableList<Row>, b: MutableList<Row>) {
        h.add(row(title("Плеер")))
        b.add(
            row(
                big(ICON_PREV) { sendMedia(KeyEvent.KEYCODE_MEDIA_PREVIOUS) },
                big(ICON_PLAY_PAUSE) { sendMedia(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
                big(ICON_NEXT) { sendMedia(KeyEvent.KEYCODE_MEDIA_NEXT) }
            )
        )
        val playing = try {
            audio().isMusicActive
        } catch (e: Exception) {
            false
        }
        b.add(row(note(if (playing) "Сейчас играет музыка" else "Сейчас ничего не играет")))
        b.add(row(note("Кнопки управляют тем плеером, который запущен на телефоне: Spotify, YouTube Music, Яндекс Музыка и другими.")))
    }

    private fun buildClip(h: MutableList<Row>, b: MutableList<Row>) {
        val saved = prefs.savedClips
        h.add(row(title("Буфер обмена (${saved.size}/${Prefs.MAX_CLIPS})")))
        h.add(
            row(
                button("Копировать") { copyField() },
                button("Вставить") { pasteClipboard() },
                button("Сохранить") { saveClip() }
            )
        )
        b.add(
            row(
                toggle("Автосохранение скопированного", prefs.autoSaveClips) {
                    prefs.autoSaveClips = !prefs.autoSaveClips
                    rebuild()
                }
            )
        )
        if (saved.isEmpty()) {
            b.add(row(note("Здесь будет всё, что вы копируете (до ${Prefs.MAX_CLIPS} записей). Тап по записи вставляет её, крестик удаляет.")))
            return
        }
        b.add(
            row(
                button("Очистить всё") {
                    prefs.savedClips = emptyList()
                    rebuild()
                }
            )
        )
        // Карточки в 2 колонки; пустая ячейка добивает последний ряд, чтобы карточка не растягивалась
        var i = 0
        while (i < saved.size) {
            val left = i
            val right = i + 1
            val a = card(saved[left], { listener?.onPanelInsert(saved[left]) }, { removeClip(left) })
            val second: Cell = if (right < saved.size) {
                card(saved[right], { listener?.onPanelInsert(saved[right]) }, { removeClip(right) })
            } else {
                note("")
            }
            b.add(row(a, second))
            i += 2
        }
    }

    private fun buildHistory(h: MutableList<Row>, b: MutableList<Row>) {
        val list = prefs.history
        h.add(row(title("Журнал сообщений (${list.size})")))
        h.add(
            row(
                button("Повторить") { open(Mode.REPEAT) },
                button("Копировать всё") { copyAllHistory() }
            )
        )
        if (list.isEmpty()) {
            b.add(row(note("Пока пусто. Отправленные сообщения сохраняются здесь.")))
        } else {
            b.add(row(button("Очистить журнал") {
                prefs.history = emptyList()
                rebuild()
            }))
            list.forEachIndexed { i, t ->
                b.add(row(item(t) { listener?.onPanelInsert(t) }, delete { removeHistory(i) }))
            }
        }
    }

    private fun buildRepeat(h: MutableList<Row>, b: MutableList<Row>) {
        h.add(row(title("Повтор сообщения")))
        b.add(row(note("Отправит текст из поля ввода несколько раз подряд.")))
        val go = accent("Отправить ×${prefs.repeatCount}") { doRepeat() }
        repeatGo = go
        b.add(
            row(
                slider("Количество", Prefs.REPEAT_MIN, Prefs.REPEAT_MAX, 5, prefs.repeatCount) { v ->
                    prefs.repeatCount = v
                    go.label = "Отправить ×$v"
                }
            )
        )
        b.add(row(go))
        b.add(row(button("К журналу") { open(Mode.HISTORY) }))
    }

    private fun buildSettings(h: MutableList<Row>, b: MutableList<Row>) {
        h.add(row(title("Настройки")))

        b.add(row(section("Шрифт")))
        var start = 0
        while (start < Fonts.ALL.size) {
            val cells = ArrayList<Cell>()
            for (i in start until min(start + 3, Fonts.ALL.size)) {
                cells.add(
                    button(Fonts.ALL[i].title, active = prefs.fontIndex == i, fontIndex = i) {
                        prefs.fontIndex = i
                        theme.typeface = Fonts.typeface(i)
                        settingsChanged()
                    }
                )
            }
            b.add(Row(cells))
            start += 3
        }

        b.add(row(section("Одной рукой")))
        b.add(Row(HandMode.values().map { m ->
            button(m.title, active = prefs.hand == m) {
                prefs.hand = m
                settingsChanged()
            }
        }))

        b.add(row(section("Ввод и отклик")))
        b.add(row(toggle("Звук", prefs.sound) {
            prefs.sound = !prefs.sound
            settingsChanged()
        }))
        b.add(row(toggle("Вибрация", prefs.vibration) {
            prefs.vibration = !prefs.vibration
            settingsChanged()
        }))
        b.add(row(toggle("Вспышка и волна при нажатии", prefs.fx) {
            prefs.fx = !prefs.fx
            settingsChanged()
        }))
        b.add(row(toggle("Свайп-ввод", prefs.swipeInput) {
            prefs.swipeInput = !prefs.swipeInput
            settingsChanged()
        }))
        b.add(row(toggle("Ряд цифр", prefs.numberRow) {
            prefs.numberRow = !prefs.numberRow
            settingsChanged()
        }))

        b.add(row(section("Размер")))
        b.add(
            row(
                slider("Высота клавиш", Prefs.KEY_HEIGHT_MIN, Prefs.KEY_HEIGHT_MAX, 1, prefs.keyHeightDp) { v ->
                    prefs.keyHeightDp = v
                    listener?.onSettingsChanged()
                }
            )
        )
    }

    private fun settingsChanged() {
        listener?.onSettingsChanged()
        rebuild()
    }

    // ------------------------------------------------------------------
    // Действия
    // ------------------------------------------------------------------

    private fun toast(msg: String) {
        listener?.onToast(msg)
    }

    private fun audio(): AudioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun clipboard(): ClipboardManager =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private fun sendMedia(code: Int) {
        try {
            val am = audio()
            val t = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
            am.dispatchMediaKeyEvent(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
        } catch (e: Exception) {
            toast("Не удалось отправить команду плееру")
            return
        }
        handler.removeCallbacks(statusRefresh)
        handler.postDelayed(statusRefresh, STATUS_REFRESH_MS)
    }

    private fun copyToClipboard(text: String, okMessage: String) {
        try {
            clipboard().setPrimaryClip(ClipData.newPlainText("Dragon", text))
            toast(okMessage)
        } catch (e: Exception) {
            toast("Нет доступа к записи в буфер обмена")
        }
    }

    private fun copyField() {
        val t = listener?.fieldText().orEmpty()
        if (t.isEmpty()) {
            toast("Поле пусто")
            return
        }
        copyToClipboard(t, "Скопировано ✓")
        if (prefs.autoPushClip(t)) {
            lastSynced = t
            if (mode == Mode.CLIP) rebuild()
        }
    }

    /**
     * Подхватывает то, что сейчас лежит в системном буфере (автосохранение), если оно ещё не учтено.
     * Помеченные приложением как конфиденциальные тексты (пароли из менеджеров) не сохраняются.
     */
    private fun syncClipboard() {
        if (!prefs.autoSaveClips) return
        try {
            val clip = clipboard().primaryClip ?: return
            if (clip.itemCount <= 0) return
            if (clip.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true) return
            val text = clip.getItemAt(0).coerceToText(context)?.toString() ?: return
            if (text == lastSynced) return
            lastSynced = text
            prefs.autoPushClip(text)
        } catch (e: Exception) {
            // нет доступа к буферу: автосохранение просто пропускается
        }
    }

    private fun pasteClipboard() {
        val text: String? = try {
            val clip = clipboard().primaryClip
            if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context)?.toString() else null
        } catch (e: Exception) {
            toast("Нет доступа к чтению буфера обмена")
            return
        }
        if (text.isNullOrEmpty()) {
            toast("Буфер пуст")
            return
        }
        listener?.onPanelInsert(text)
        toast("Вставлено ✓")
    }

    private fun saveClip() {
        val t = listener?.fieldText().orEmpty().trim()
        if (t.isEmpty()) {
            toast("Сначала введите текст")
            return
        }
        if (!prefs.pushClip(t)) {
            toast("Текст слишком длинный (до ${Prefs.MAX_CLIP_LEN} символов)")
            return
        }
        rebuild()
        toast("Сохранено в буфер ✓")
    }

    private fun removeClip(index: Int) {
        val list = prefs.savedClips.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        prefs.savedClips = list
        rebuild()
    }

    private fun removeHistory(index: Int) {
        val list = prefs.history.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        prefs.history = list
        rebuild()
    }

    private fun copyAllHistory() {
        val list = prefs.history
        if (list.isEmpty()) {
            toast("Журнал пуст")
            return
        }
        copyToClipboard(list.joinToString("\n"), "Журнал скопирован ✓")
    }

    private fun doRepeat() {
        val t = listener?.fieldText().orEmpty().trim()
        if (t.isEmpty()) {
            toast("Сначала напиши текст")
            return
        }
        listener?.onRepeatSend(t, prefs.repeatCount)
    }

    // ------------------------------------------------------------------
    // Раскладка
    // ------------------------------------------------------------------

    private fun baseHeightDp(k: Kind): Float = when (k) {
        Kind.TITLE -> H_TITLE
        Kind.SECTION -> H_SECTION
        Kind.NOTE -> 0f
        Kind.BUTTON -> H_BUTTON
        Kind.ACCENT -> H_ACCENT
        Kind.BIG -> H_BIG
        Kind.ITEM -> H_ITEM
        Kind.DELETE -> H_ITEM
        Kind.TOGGLE -> H_TOGGLE
        Kind.SLIDER -> H_SLIDER
        Kind.CARD -> CARD_MIN_H
    }

    /** Расставляет ячейки строк сверху вниз, возвращает нижнюю границу последней строки */
    private fun layoutRows(rows: List<Row>, left: Float, width: Float, startY: Float): Float {
        var y = startY
        val gap = dp(CELL_GAP)
        for (row in rows) {
            val n = row.cells.size
            var fixed = 0f
            var weights = 0f
            for (cell in row.cells) {
                if (cell.fixedDp > 0f) fixed += dp(cell.fixedDp) else weights += cell.weight
            }
            val avail = max(0f, width - gap * (n - 1) - fixed)
            var x = left
            var rowH = 0f
            for (cell in row.cells) {
                val cw = when {
                    cell.fixedDp > 0f -> dp(cell.fixedDp)
                    weights > 0f -> avail * cell.weight / weights
                    else -> 0f
                }
                cell.rect.left = x
                cell.rect.right = x + cw
                if (cell.kind == Kind.NOTE) {
                    textPaint.typeface = theme.typeface
                    textPaint.textSize = sp(12.5f)
                    cell.lines = wrap(cell.label, cw - dp(12f))
                    rowH = max(rowH, cell.lines.size * dp(NOTE_LINE) + dp(10f))
                } else if (cell.kind == Kind.CARD) {
                    textPaint.typeface = theme.typeface
                    textPaint.textSize = sp(13f)
                    cell.lines = wrapLimited(cell.label, cw - dp(38f), CARD_MAX_LINES)
                    rowH = max(rowH, max(dp(CARD_MIN_H), cell.lines.size * dp(CARD_LINE) + dp(20f)))
                } else {
                    rowH = max(rowH, dp(baseHeightDp(cell.kind)))
                }
                x += cw + gap
            }
            for (cell in row.cells) {
                cell.rect.top = y
                cell.rect.bottom = y + rowH
            }
            row.top = y
            row.height = rowH
            y += rowH + dp(ROW_GAP)
        }
        return if (rows.isEmpty()) startY else y - dp(ROW_GAP)
    }

    /** Перенос по словам, но не больше [maxLines] строк: у последней хвост заменяется на «…» */
    private fun wrapLimited(text: String, maxW: Float, maxLines: Int): List<String> {
        val all = wrap(text, maxW)
        if (all.size <= maxLines) return all
        val out = ArrayList(all.subList(0, maxLines))
        out[maxLines - 1] = TextUtils.ellipsize(out[maxLines - 1] + "\u2026", textPaint, maxW, TextUtils.TruncateAt.END).toString()
        return out
    }

    /** Перенос по словам по текущим настройкам textPaint */
    private fun wrap(text: String, maxW: Float): List<String> {
        val out = ArrayList<String>()
        if (maxW <= 0f) return listOf(text)
        var line = StringBuilder()
        for (word in text.split(' ')) {
            val cand = if (line.isEmpty()) word else "$line $word"
            if (textPaint.measureText(cand) <= maxW) {
                line = StringBuilder(cand)
            } else {
                if (line.isNotEmpty()) {
                    out.add(line.toString())
                    line = StringBuilder()
                }
                var w = word
                while (w.isNotEmpty() && textPaint.measureText(w) > maxW) {
                    val n = textPaint.breakText(w, true, maxW, null)
                    if (n <= 0) break
                    out.add(w.substring(0, n))
                    w = w.substring(n)
                }
                line.append(w)
            }
        }
        if (line.isNotEmpty()) out.add(line.toString())
        return out
    }

    private fun relayout() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padH = dp(PAD_H)
        val keyH = keyHeightPx()
        val contentW = w - 2f * padH
        val keysTop = h - dp(PAD_BOTTOM) - bottomInset - keyH

        val headerEnd = layoutRows(headerRows, padH, contentW, dp(PAD_TOP))
        val bodyTop = if (headerRows.isEmpty()) dp(PAD_TOP) else headerEnd + dp(ROW_GAP)
        val bodyBottom = max(bodyTop + dp(MIN_BODY), keysTop - dp(BOTTOM_GAP))
        bodyRect.set(padH, bodyTop, w - padH, bodyBottom)
        bodyContentH = layoutRows(bodyRows, padH, contentW, 0f)

        val gap = dp(KEY_GAP)
        var total = 0f
        KEY_WEIGHTS.forEach { total += it }
        val unit = (contentW - gap * (KEY_WEIGHTS.size - 1)) / total
        var x = padH
        for (i in keyRects.indices) {
            val kw = unit * KEY_WEIGHTS[i]
            keyRects[i].set(x, keysTop, x + kw, keysTop + keyH)
            x += kw + gap
        }

        scrollY = scrollY.coerceIn(0f, maxScroll())
    }

    private fun maxScroll(): Float = max(0f, bodyContentH - bodyRect.height())

    private fun scrollBy(d: Float) {
        scrollY = (scrollY + d).coerceIn(0f, maxScroll())
        invalidate()
    }

    // ------------------------------------------------------------------
    // Поиск элементов под пальцем
    // ------------------------------------------------------------------

    private fun hitRows(rows: List<Row>, x: Float, y: Float): Cell? {
        for (r in rows) {
            for (cell in r.cells) {
                if (cell.rect.contains(x, y)) return cell
            }
        }
        return null
    }

    private fun isTappable(c: Cell?): Boolean = c != null && c.action != null

    private fun keyIndexAt(x: Float, y: Float): Int {
        val hx = dp(KEY_GAP) / 2f
        val vy = dp(4f)
        for (i in keyRects.indices) {
            val r = keyRects[i]
            if (x >= r.left - hx && x <= r.right + hx && y >= r.top - vy && y <= r.bottom + vy) return i
        }
        return -1
    }

    private fun bodyY(y: Float): Float = y - bodyRect.top + scrollY

    /** Крестик в правом верхнем углу карточки */
    private fun inCorner(c: Cell, x: Float, y: Float): Boolean =
        c.kind == Kind.CARD && c.onCorner != null &&
            x > c.rect.right - dp(CARD_CORNER) && y < c.rect.top + dp(CARD_CORNER)

    // ------------------------------------------------------------------
    // Слайдер
    // ------------------------------------------------------------------

    private fun trackLeft(c: Cell) = c.rect.left + dp(16f)

    private fun trackRight(c: Cell) = c.rect.right - dp(16f)

    private fun trackY(c: Cell) = c.rect.bottom - dp(16f)

    private fun updateSlider(x: Float) {
        val c = sliderCell ?: return
        val x0 = trackLeft(c)
        val x1 = trackRight(c)
        if (x1 <= x0 || c.max <= c.min) return
        val frac = ((x - x0) / (x1 - x0)).coerceIn(0f, 1f)
        val raw = c.min + frac * (c.max - c.min)
        val stepped = c.min + ((raw - c.min) / c.step).roundToInt() * c.step
        val v = stepped.coerceIn(c.min, c.max)
        if (v != c.value) {
            c.value = v
            c.onValue?.invoke(v)
            relayout()
            invalidate()
        }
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
        scroller.forceFinished(true)
        cancelTouch()

        downX = e.x
        downY = e.y
        lastY = e.y
        scrolling = false
        velocity = VelocityTracker.obtain().also { it.addMovement(e) }

        val k = keyIndexAt(e.x, e.y)
        when {
            k >= 0 -> {
                zone = Zone.KEY
                keyIndex = k
                pressedKey = k
                // Стирание: сразу одно, потом автоповтор при удержании
                if (k == 2) {
                    listener?.onKeyFeedback()
                    listener?.onPanelBackspace()
                    handler.postDelayed(backRepeat, REPEAT_DELAY_MS)
                }
            }
            e.y < bodyRect.top -> {
                zone = Zone.HEADER
                val c = hitRows(headerRows, e.x, e.y)
                pressedCell = if (isTappable(c)) c else null
            }
            e.y <= bodyRect.bottom -> {
                val cy = bodyY(e.y)
                val c = hitRows(bodyRows, e.x, cy)
                if (c != null && c.kind == Kind.SLIDER && cy > c.rect.top + c.rect.height() * 0.38f) {
                    zone = Zone.SLIDER
                    sliderCell = c
                    listener?.onKeyFeedback()
                    updateSlider(e.x)
                } else {
                    zone = Zone.BODY
                    pressedCell = if (isTappable(c)) c else null
                    cornerHit = c != null && inCorner(c, e.x, cy)
                }
            }
            else -> zone = Zone.NONE
        }
        invalidate()
    }

    private fun onMove(e: MotionEvent) {
        velocity?.addMovement(e)
        val dy = e.y - lastY
        lastY = e.y

        when (zone) {
            Zone.SLIDER -> updateSlider(e.x)
            Zone.BODY, Zone.HEADER -> {
                if (!scrolling && (abs(e.x - downX) > touchSlop || abs(e.y - downY) > touchSlop)) {
                    if (zone == Zone.BODY) scrolling = true
                    pressedCell = null
                }
                if (scrolling) scrollBy(-dy)
            }
            Zone.KEY -> {
                if (keyIndex != 2) {
                    // Палец ушёл с клавиши: подсветка гаснет, нажатие не сработает
                    val want = if (keyIndexAt(e.x, e.y) == keyIndex) keyIndex else -1
                    if (pressedKey != want) {
                        pressedKey = want
                        invalidate()
                    }
                }
            }
            Zone.NONE -> Unit
        }
    }

    private fun onUp(e: MotionEvent) {
        handler.removeCallbacks(backRepeat)
        velocity?.addMovement(e)

        var fire: (() -> Unit)? = null
        var keyAction = -1

        when (zone) {
            Zone.BODY -> {
                if (scrolling) {
                    velocity?.let { vt ->
                        vt.computeCurrentVelocity(1000, maxFling.toFloat())
                        if (abs(vt.yVelocity) > minFling) {
                            scroller.fling(
                                0, scrollY.toInt(), 0, (-vt.yVelocity).toInt(),
                                0, 0, 0, maxScroll().toInt()
                            )
                        }
                    }
                } else {
                    val c = pressedCell
                    val cy = bodyY(e.y)
                    if (c != null && c.rect.contains(e.x, cy)) {
                        fire = if (cornerHit) {
                            if (inCorner(c, e.x, cy)) c.onCorner else null
                        } else {
                            c.action
                        }
                    }
                }
            }
            Zone.HEADER -> {
                val c = pressedCell
                if (c != null && c.rect.contains(e.x, e.y)) fire = c.action
            }
            Zone.KEY -> if (pressedKey == keyIndex && keyIndex in 0..1) keyAction = keyIndex
            Zone.SLIDER, Zone.NONE -> Unit
        }

        velocity?.recycle()
        velocity = null
        resetPress()

        if (fire != null) {
            listener?.onKeyFeedback()
            fire.invoke()
        }
        when (keyAction) {
            0 -> {
                listener?.onKeyFeedback()
                listener?.onPanelClose()
            }
            1 -> {
                listener?.onKeyFeedback()
                listener?.onPanelInsert(" ")
            }
        }
    }

    private fun cancelTouch() {
        handler.removeCallbacks(backRepeat)
        velocity?.recycle()
        velocity = null
        resetPress()
    }

    private fun resetPress() {
        zone = Zone.NONE
        pressedCell = null
        sliderCell = null
        keyIndex = -1
        pressedKey = -1
        scrolling = false
        cornerHit = false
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
        handler.removeCallbacks(statusRefresh)
        cancelTouch()
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------
    // Отрисовка
    // ------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        theme.tick()
        if (scroller.computeScrollOffset()) {
            scrollY = scroller.currY.toFloat().coerceIn(0f, maxScroll())
        }
        val g = theme.glow

        drawBackground(c, g)

        for (r in headerRows) drawRow(c, r, g)

        if (bodyRect.height() > 0f) {
            c.save()
            c.clipRect(bodyRect)
            c.translate(0f, bodyRect.top - scrollY)
            val viewTop = scrollY
            val viewBottom = scrollY + bodyRect.height()
            for (r in bodyRows) {
                if (r.top + r.height < viewTop || r.top > viewBottom) continue
                drawRow(c, r, g)
            }
            c.restore()
            drawScrollbar(c, g)
        }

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

    private fun drawScrollbar(c: Canvas, g: GlowEngine) {
        val range = maxScroll()
        if (range <= 0f) return
        val h = bodyRect.height()
        val thumbH = max(dp(24f), h * h / bodyContentH)
        val y = bodyRect.top + (scrollY / range) * (h - thumbH)
        val x = bodyRect.right - dp(4f)
        fillPaint.shader = null
        fillPaint.color = ColorUtils.setAlphaComponent(g.color, 150)
        c.drawRoundRect(x - dp(1.5f), y, x + dp(1.5f), y + thumbH, dp(1.5f), dp(1.5f), fillPaint)
    }

    private fun drawRow(c: Canvas, row: Row, g: GlowEngine) {
        for (cell in row.cells) drawCell(c, cell, g)
    }

    private fun drawCell(c: Canvas, cell: Cell, g: GlowEngine) {
        val r = cell.rect
        val pressed = pressedCell === cell || sliderCell === cell
        when (cell.kind) {
            Kind.TITLE -> {
                drawLabel(
                    c, cell.label, r.centerX(), r.centerY(), r.width(), sp(15f),
                    g.color, theme.typeface, Paint.Align.CENTER, true
                )
            }
            Kind.SECTION -> {
                drawLabel(
                    c, cell.label, r.left + dp(4f), r.centerY() + dp(2f), r.width(), sp(11.5f),
                    DIM_TEXT, theme.typeface, Paint.Align.LEFT, false
                )
            }
            Kind.NOTE -> {
                textPaint.typeface = theme.typeface
                textPaint.textSize = sp(12.5f)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.color = NOTE_TEXT
                val lh = dp(NOTE_LINE)
                val fm = textPaint.fontMetrics
                var y = r.top + dp(5f) + lh / 2f
                for (line in cell.lines) {
                    c.drawText(line, r.centerX(), y - (fm.ascent + fm.descent) / 2f, textPaint)
                    y += lh
                }
            }
            Kind.BUTTON, Kind.ACCENT, Kind.ITEM -> {
                val isAccent = cell.kind == Kind.ACCENT
                drawPlate(c, r, pressed, cell.active, isAccent, g)
                val color = when {
                    pressed || isAccent -> Color.WHITE
                    cell.active -> g.color
                    else -> CELL_TEXT
                }
                val tf = if (cell.fontIndex >= 0) fontFaces[cell.fontIndex] else theme.typeface
                if (cell.kind == Kind.ITEM) {
                    drawLabel(
                        c, cell.label, r.left + dp(12f), r.centerY(), r.width() - dp(20f), sp(14f),
                        color, tf, Paint.Align.LEFT, false
                    )
                } else {
                    drawLabel(
                        c, cell.label, r.centerX(), r.centerY(), r.width() - dp(12f), sp(14f),
                        color, tf, Paint.Align.CENTER, true
                    )
                }
            }
            Kind.BIG -> {
                drawPlate(c, r, pressed, false, false, g)
                cell.icon?.let {
                    drawIcon(c, it, r.centerX(), r.centerY(), dp(30f), 2f, if (pressed) Color.WHITE else g.color)
                }
            }
            Kind.DELETE -> {
                drawPlate(c, r, pressed, false, false, g)
                cell.icon?.let {
                    drawIcon(c, it, r.centerX(), r.centerY(), dp(16f), 2f, if (pressed) Color.WHITE else DIM_TEXT)
                }
            }
            Kind.CARD -> drawCard(c, cell, pressed, g)
            Kind.TOGGLE -> drawToggle(c, cell, pressed, g)
            Kind.SLIDER -> drawSlider(c, cell, pressed, g)
        }
    }

    /** Карточка буфера в стиле Samsung: скруглённая плашка, до 3 строк текста, крестик справа сверху */
    private fun drawCard(c: Canvas, cell: Cell, pressed: Boolean, g: GlowEngine) {
        val r = cell.rect
        val rad = dp(CARD_RADIUS)
        val onCorner = pressed && cornerHit

        fillPaint.style = Paint.Style.FILL
        fillPaint.shader = null
        fillPaint.color = if (pressed && !onCorner) CARD_FILL_PRESSED else CARD_FILL
        c.drawRoundRect(r, rad, rad, fillPaint)
        strokePaint.strokeWidth = dp(1f)
        strokePaint.color = PLATE_EDGE
        c.drawRoundRect(r, rad, rad, strokePaint)

        textPaint.clearShadowLayer()
        textPaint.typeface = theme.typeface
        textPaint.textSize = sp(13f)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = CELL_TEXT
        val lh = dp(CARD_LINE)
        val fm = textPaint.fontMetrics
        var y = r.top + dp(10f) + lh / 2f
        for (line in cell.lines) {
            c.drawText(line, r.left + dp(10f), y - (fm.ascent + fm.descent) / 2f, textPaint)
            y += lh
        }

        val cx = r.right - dp(16f)
        val cy = r.top + dp(16f)
        if (onCorner) {
            fillPaint.color = ColorUtils.setAlphaComponent(g.color, 90)
            c.drawCircle(cx, cy, dp(12f), fillPaint)
        }
        drawIcon(c, ICON_CLOSE, cx, cy, dp(12f), 2f, if (onCorner) Color.WHITE else DIM_TEXT)
    }

    /** Плашка со срезанными углами (как ячейки смайлов) */
    private fun drawPlate(c: Canvas, r: RectF, pressed: Boolean, active: Boolean, accent: Boolean, g: GlowEngine) {
        val ch = min(dp(CHAMFER), min(r.width(), r.height()) / 2f)
        platePath.reset()
        platePath.moveTo(r.left + ch, r.top)
        platePath.lineTo(r.right - ch, r.top)
        platePath.lineTo(r.right, r.top + ch)
        platePath.lineTo(r.right, r.bottom - ch)
        platePath.lineTo(r.right - ch, r.bottom)
        platePath.lineTo(r.left + ch, r.bottom)
        platePath.lineTo(r.left, r.bottom - ch)
        platePath.lineTo(r.left, r.top + ch)
        platePath.close()

        shaderMatrix.setScale(1f, max(1f, r.height()))
        shaderMatrix.postTranslate(0f, r.top)
        val sh = if (pressed) plateShaderPressed else plateShader
        sh.setLocalMatrix(shaderMatrix)
        fillPaint.style = Paint.Style.FILL
        fillPaint.shader = sh
        c.drawPath(platePath, fillPaint)
        fillPaint.shader = null

        if (accent) {
            fillPaint.color = ColorUtils.setAlphaComponent(g.color, if (pressed) 120 else 70)
            c.drawPath(platePath, fillPaint)
        }

        val lit = active || accent
        strokePaint.strokeWidth = dp(if (lit) 1.6f else 1f)
        strokePaint.color = if (lit) g.color else PLATE_EDGE
        c.drawPath(platePath, strokePaint)
    }

    private fun drawToggle(c: Canvas, cell: Cell, pressed: Boolean, g: GlowEngine) {
        val r = cell.rect
        drawPlate(c, r, pressed, false, false, g)
        drawLabel(
            c, cell.label, r.left + dp(12f), r.centerY(), r.width() - dp(76f), sp(14f),
            if (pressed) Color.WHITE else CELL_TEXT, theme.typeface, Paint.Align.LEFT, false
        )

        val tw = dp(42f)
        val th = dp(22f)
        val tx1 = r.right - dp(12f)
        val tx0 = tx1 - tw
        val ty0 = r.centerY() - th / 2f
        val on = cell.checked

        fillPaint.shader = null
        fillPaint.style = Paint.Style.FILL
        fillPaint.color = if (on) ColorUtils.setAlphaComponent(g.color, 90) else 0xFF1A1B20.toInt()
        c.drawRoundRect(tx0, ty0, tx1, ty0 + th, th / 2f, th / 2f, fillPaint)
        strokePaint.strokeWidth = dp(1.4f)
        strokePaint.color = if (on) g.color else 0x44FFFFFF
        c.drawRoundRect(tx0, ty0, tx1, ty0 + th, th / 2f, th / 2f, strokePaint)

        val cx = if (on) tx1 - dp(11f) else tx0 + dp(11f)
        fillPaint.color = if (on) g.color else 0xFF8A8E98.toInt()
        c.drawCircle(cx, r.centerY(), dp(7.5f), fillPaint)
    }

    private fun drawSlider(c: Canvas, cell: Cell, pressed: Boolean, g: GlowEngine) {
        val r = cell.rect
        drawPlate(c, r, false, false, false, g)

        val topY = r.top + dp(17f)
        drawLabel(
            c, cell.label, r.left + dp(12f), topY, r.width() * 0.6f, sp(14f),
            CELL_TEXT, theme.typeface, Paint.Align.LEFT, false
        )
        drawLabel(
            c, cell.value.toString(), r.right - dp(12f), topY, r.width() * 0.3f, sp(15f),
            g.color, theme.typeface, Paint.Align.RIGHT, false
        )

        val x0 = trackLeft(cell)
        val x1 = trackRight(cell)
        val ty = trackY(cell)
        val gh = dp(6f)
        val frac = if (cell.max > cell.min) (cell.value - cell.min).toFloat() / (cell.max - cell.min) else 0f
        val tx = x0 + (x1 - x0) * frac

        fillPaint.shader = null
        fillPaint.style = Paint.Style.FILL
        fillPaint.color = GROOVE
        c.drawRoundRect(x0, ty - gh / 2f, x1, ty + gh / 2f, gh / 2f, gh / 2f, fillPaint)
        strokePaint.strokeWidth = dp(1f)
        strokePaint.color = PLATE_EDGE
        c.drawRoundRect(x0, ty - gh / 2f, x1, ty + gh / 2f, gh / 2f, gh / 2f, strokePaint)

        fillPaint.color = ColorUtils.setAlphaComponent(g.color, (g.intensity * 255f).toInt())
        c.drawRoundRect(x0, ty - gh / 2f, max(tx, x0 + gh), ty + gh / 2f, gh / 2f, gh / 2f, fillPaint)

        // Свечение и ползунок
        fillPaint.color = ColorUtils.setAlphaComponent(g.color, if (pressed) 110 else 60)
        c.drawCircle(tx, ty, dp(if (pressed) 16f else 13f), fillPaint)
        fillPaint.color = Color.WHITE
        c.drawCircle(tx, ty, dp(8.5f), fillPaint)
    }

    private fun drawKeys(c: Canvas, g: GlowEngine) {
        val skin = theme.skin

        for (i in keyRects.indices) {
            val r = keyRects[i]
            val pressed = pressedKey == i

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
            textPaint.typeface = theme.typeface
            if (pressed) {
                textPaint.setShadowLayer(dp(17f), 0f, 0f, g.color)
            } else {
                textPaint.setShadowLayer(dp(3f), 0f, dp(1f), Color.BLACK)
            }
            when (i) {
                0 -> drawKeyLabel(c, TEXT_ABC, r.centerX(), r.centerY(), sp(14f), color)
                1 -> drawKeyLabel(c, TEXT_SPACE, r.centerX(), r.centerY(), sp(14f), color)
                else -> drawIcon(c, Icons.backspace, r.centerX(), r.centerY(), dp(22f), 2f, color)
            }
            textPaint.clearShadowLayer()
            c.restore()
        }
    }

    private fun drawKeyLabel(c: Canvas, s: String, cx: Float, cy: Float, sizePx: Float, color: Int) {
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = sizePx
        textPaint.color = color
        val fm = textPaint.fontMetrics
        c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    /**
     * Текст в одну строку с центровкой по вертикали около [cy].
     * [shrink] = true: длинный текст сначала уменьшается (до 62%), потом обрезается с «…».
     */
    private fun drawLabel(
        c: Canvas,
        s: String,
        x: Float,
        cy: Float,
        maxW: Float,
        size: Float,
        color: Int,
        tf: Typeface,
        align: Paint.Align,
        shrink: Boolean
    ) {
        textPaint.clearShadowLayer()
        textPaint.typeface = tf
        textPaint.textAlign = align
        textPaint.textSize = size
        textPaint.color = color
        val w = textPaint.measureText(s)
        if (shrink && w > maxW && w > 0f) {
            textPaint.textSize = max(size * maxW / w, size * 0.62f)
        }
        val out = if (textPaint.measureText(s) > maxW) {
            TextUtils.ellipsize(s, textPaint, maxW, TextUtils.TruncateAt.END).toString()
        } else {
            s
        }
        val fm = textPaint.fontMetrics
        c.drawText(out, x, cy - (fm.ascent + fm.descent) / 2f, textPaint)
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
