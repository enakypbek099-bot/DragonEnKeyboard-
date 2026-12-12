package com.dragon.keyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils

/**
 * Экран-лончер Dragon Keyboard.
 *
 * Чистый Kotlin + Android SDK (без AppCompat / Compose / WebView).
 *  - Приветствие с RGB-переливом букв и рамок (как подсветка на клавиатуре).
 *  - Пошаговая настройка: включить клавиатуру -> выбрать клавиатуру -> проверить ввод.
 *  - Вкладки: Настройка, Темы, Шрифты, Языки, Стикеры.
 *
 * Анимация: один общий цикл на кадр (~30 fps), обновляются только видимые элементы.
 */
class MainActivity : Activity() {

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

        /** Период полного круга цветов на этом экране, мс */
        private const val CYCLE_MS = 9_000L

        private val BG = 0xFF07080C.toInt()
        private val CARD = 0xFF11141B.toInt()
        private val FIELD = 0xFF0B0D12.toInt()
        private val LINE = 0xFF2A2F3C.toInt()
        private val GRAY = 0xFF8A93A6.toInt()
        private val GREEN = 0xFF22E46C.toInt()
        private val WHITE = 0xFFFFFFFF.toInt()

        /** Постоянные акценты тем без RGB-переливания */
        private val COSMOS_ACCENT = 0xFF4DE8FF.toInt()
        private val CARBON_ACCENT = 0xFFFF1E2D.toInt()

        /** Та же палитра, что и в GlowEngine клавиатуры */
        private val PALETTE = intArrayOf(
            0xFFFF2A2A.toInt(), // красный
            0xFFFFC81E.toInt(), // жёлтый
            0xFF2F86FF.toInt(), // синий
            0xFF22E46C.toInt(), // зелёный
            0xFFB45CFF.toInt()  // фиолетовый
        )

        /** Плавный цвет по кругу палитры, t — любое число (берётся дробная часть) */
        private fun rgbAt(t: Float): Int {
            val n = PALETTE.size
            val x = (((t % 1f) + 1f) % 1f) * n
            val i = x.toInt() % n
            val f = x - x.toInt()
            return ColorUtils.blendARGB(PALETTE[i], PALETTE[(i + 1) % n], f)
        }
    }

    private val tabLabels = listOf("Настройка", "Темы", "Шрифты", "Языки", "Стикеры")

    private lateinit var prefs: Prefs
    private lateinit var pageHost: FrameLayout

    private var phase = 0f
    private var lastFrame = 0L
    private var currentTab = 0

    // Колбэки кадра: общие (шапка, вкладки) и по страницам
    private val headerCbs = ArrayList<() -> Unit>()
    private val pageCbs = HashMap<Int, ArrayList<() -> Unit>>()
    private var buildTarget: ArrayList<() -> Unit> = headerCbs

    private var setupPage: View? = null
    private var step1Status: TextView? = null
    private var step2Status: TextView? = null

    private val ticker = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            if (now - lastFrame >= 33L) {
                lastFrame = now
                phase = (now % CYCLE_MS) / CYCLE_MS.toFloat()
                for (cb in headerCbs) cb()
                pageCbs[currentTab]?.let { list -> for (cb in list) cb() }
            }
            window.decorView.postOnAnimation(this)
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        setContentView(buildRoot())
        showTab(requestedTab(intent))
    }

    /** Клавиатура («...» -> Темы) открывает приложение на нужной вкладке; singleTop доставляет intent сюда */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.hasExtra("tab") == true) showTab(requestedTab(intent))
    }

    private fun requestedTab(i: Intent?): Int =
        (i?.getIntExtra("tab", 0) ?: 0).coerceIn(0, tabLabels.lastIndex)

    override fun onResume() {
        super.onResume()
        refreshStatus()
        window.decorView.postOnAnimation(ticker)
    }

    override fun onPause() {
        window.decorView.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshStatus()
    }

    // ---------------------------------------------------------------- helpers

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun reg(cb: () -> Unit) {
        buildTarget.add(cb)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun LinearLayout.addTo(v: View, topDp: Int = 12) {
        addView(v, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(topDp) })
    }

    /** Фон с RGB-рамкой, цвет рамки переливается */
    private fun neonBg(view: View, fill: Int, radiusDp: Int, strokeDp: Int, offset: Float) {
        val gd = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(strokeDp), rgbAt(offset))
        }
        view.background = gd
        reg { gd.setStroke(dp(strokeDp), rgbAt(phase + offset)) }
    }

    /** Фон со спокойной серой рамкой */
    private fun calmBg(view: View, fill: Int, radiusDp: Int) {
        view.background = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), LINE)
        }
    }

    private fun label(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun neonButton(text: String, offset: Float, onClick: () -> Unit): TextView {
        val t = TextView(this).apply {
            this.text = text
            setTextColor(WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            isClickable = true
            setOnClickListener { onClick() }
            setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> v.alpha = 0.7f
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.alpha = 1f
                }
                false
            }
        }
        neonBg(t, CARD, 14, 2, offset)
        return t
    }

    /** Карточка; выбранная — с RGB-рамкой */
    private fun card(selected: Boolean, offset: Float): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        if (selected) neonBg(c, CARD, 16, 2, offset) else calmBg(c, CARD, 16)
        return c
    }

    private fun rgbLetters(
        text: String,
        sizeSp: Float,
        spread: Float,
        gapPx: Float = 0f,
        offset: Float = 0f
    ): RgbLetters {
        val v = RgbLetters(this, text, sizeSp, spread, gapPx, offset)
        reg { v.invalidate() }
        return v
    }

    /** Текст, каждая буква которого переливается своим цветом */
    private inner class RgbLetters(
        ctx: Context,
        private val text: String,
        sizeSp: Float,
        private val spread: Float,
        private val gap: Float,
        private val offset: Float
    ) : View(ctx) {

        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, sizeSp, resources.displayMetrics
            )
        }
        private val widths = FloatArray(text.length) { p.measureText(text[it].toString()) + gap }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val fm = p.fontMetrics
            val tw = widths.sum().toInt() + paddingLeft + paddingRight
            val th = (fm.descent - fm.ascent).toInt() + paddingTop + paddingBottom
            setMeasuredDimension(resolveSize(tw, widthSpec), resolveSize(th, heightSpec))
        }

        override fun onDraw(canvas: Canvas) {
            val fm = p.fontMetrics
            val total = widths.sum() - gap
            var x = (width - total) / 2f
            val baseline = (height - (fm.descent - fm.ascent)) / 2f - fm.ascent
            for (i in text.indices) {
                p.color = rgbAt(phase + offset + i * spread)
                canvas.drawText(text[i].toString(), x, baseline, p)
                x += widths[i]
            }
        }
    }

    // ---------------------------------------------------------------- root

    private fun buildRoot(): View {
        buildTarget = headerCbs

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), dp(32))
        }

        // Логотип: новая иконка дракона в круге
        val logoBox = FrameLayout(this).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
        }
        logoBox.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_dragon_icon)
                scaleType = ImageView.ScaleType.CENTER_CROP
            },
            FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER)
        )
        col.addView(logoBox, LinearLayout.LayoutParams(dp(104), dp(104)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        // Приветствие
        col.addTo(rgbLetters("Приветствую!", 30f, 0.045f), 16)
        col.addTo(rgbLetters("DRAGON KEYBOARD", 18f, 0.05f, gapPx = dp(3).toFloat(), offset = 0.3f), 2)

        // Декоративные клавиши D R A G O N
        val keysRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        "DRAGON".forEachIndexed { i, ch ->
            val cap = FrameLayout(this)
            neonBg(cap, CARD, 10, 2, i * 0.09f)
            cap.addView(
                rgbLetters(ch.toString(), 20f, 0f, offset = i * 0.09f + 0.2f),
                FrameLayout.LayoutParams(MATCH, MATCH)
            )
            keysRow.addView(cap, LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
            })
        }
        col.addTo(keysRow, 18)

        val sub = label("Игровая RGB-клавиатура для Android", 13f, GRAY).apply {
            gravity = Gravity.CENTER
        }
        col.addTo(sub, 14)

        // Вкладки
        col.addTo(buildTabs(), 20)

        // Контент вкладки
        pageHost = FrameLayout(this)
        col.addTo(pageHost, 12)

        return ScrollView(this).apply {
            setBackgroundColor(BG)
            isFillViewport = true
            addView(col, ViewGroup.LayoutParams(MATCH, WRAP))
        }
    }

    private fun buildTabs(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabLabels.forEachIndexed { index, name ->
            val tv = label(name, 15f, GRAY, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(10), dp(14), dp(8))
                isClickable = true
                setOnClickListener { showTab(index) }
            }
            val line = View(this)
            val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            item.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP))
            item.addView(line, LinearLayout.LayoutParams(MATCH, dp(3)))
            row.addView(item, LinearLayout.LayoutParams(WRAP, WRAP))

            reg {
                if (index == currentTab) {
                    val c = rgbAt(phase + index * 0.07f)
                    tv.setTextColor(c)
                    line.setBackgroundColor(c)
                } else {
                    tv.setTextColor(GRAY)
                    line.setBackgroundColor(Color.TRANSPARENT)
                }
            }
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun showTab(index: Int) {
        currentTab = index
        pageHost.removeAllViews()

        val cached = if (index == 0) setupPage else null
        val page: View = cached ?: run {
            val list = ArrayList<() -> Unit>()
            pageCbs[index] = list
            buildTarget = list
            val built = when (index) {
                0 -> buildSetupPage()
                1 -> buildThemesPage()
                2 -> buildFontsPage()
                3 -> buildLanguagesPage()
                else -> buildStickersPage()
            }
            buildTarget = headerCbs
            if (index == 0) setupPage = built
            built
        }
        pageHost.addView(page, FrameLayout.LayoutParams(MATCH, WRAP))
        refreshStatus()
    }

    // ---------------------------------------------------------------- setup page

    private fun isImeEnabled(): Boolean {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isImeSelected(): Boolean {
        val id = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        return id != null && id.startsWith("$packageName/")
    }

    private fun refreshStatus() {
        step1Status?.let {
            if (isImeEnabled()) {
                it.text = "✓ Клавиатура включена"
                it.setTextColor(GREEN)
            } else {
                it.text = "Пока не включена"
                it.setTextColor(GRAY)
            }
        }
        step2Status?.let {
            if (isImeSelected()) {
                it.text = "✓ Dragon Keyboard выбрана"
                it.setTextColor(GREEN)
            } else {
                it.text = "Пока не выбрана"
                it.setTextColor(GRAY)
            }
        }
    }

    private fun buildSetupPage(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        col.addTo(label("Настройка за 3 шага", 20f, WHITE, bold = true), 0)
        col.addTo(
            label(
                "Не нужно искать нужные пункты в настройках телефона — всё делается отсюда.",
                14f, GRAY
            ), 6
        )

        // Шаг 1
        col.addTo(neonButton("1. Включить клавиатуру", 0.0f) {
            try {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            } catch (e: Exception) {
                toast("Не удалось открыть настройки ввода")
            }
        }, 18)
        step1Status = label("", 13f, GRAY).apply { setPadding(dp(6), 0, 0, 0) }
        col.addTo(step1Status!!, 6)

        // Шаг 2
        col.addTo(neonButton("2. Выбрать клавиатуру", 0.2f) {
            if (!isImeEnabled()) {
                toast("Сначала включите клавиатуру (шаг 1)")
            } else {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        }, 14)
        step2Status = label("", 13f, GRAY).apply { setPadding(dp(6), 0, 0, 0) }
        col.addTo(step2Status!!, 6)

        // Шаг 3: поле теста
        col.addTo(label("3. Проверьте ввод", 16f, WHITE, bold = true), 20)
        val field = EditText(this).apply {
            hint = "Нажмите сюда и напечатайте что-нибудь…"
            setHintTextColor(GRAY)
            setTextColor(WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        neonBg(field, FIELD, 14, 2, 0.5f)
        col.addTo(field, 8)

        return col
    }

    // ---------------------------------------------------------------- themes

    private fun buildThemesPage(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addTo(label("Темы", 20f, WHITE, bold = true), 0)
        col.addTo(label("Оформление клавиатуры. Выберите одну из трёх тем.", 14f, GRAY), 6)

        val current = prefs.theme
        KbTheme.values().forEachIndexed { i, theme ->
            val active = theme == current
            val c = card(active, i * 0.15f)

            // Dragon RGB — переливающиеся буквы, остальные темы — постоянный акцентный цвет
            val title: View = when (theme) {
                KbTheme.DRAGON_RGB ->
                    rgbLetters(theme.title, 20f, 0.06f, offset = i * 0.15f).apply {
                        minimumHeight = dp(30)
                    }
                KbTheme.COSMOS_NEON -> label(theme.title, 20f, COSMOS_ACCENT, bold = true)
                KbTheme.CARBON_RED -> label(theme.title, 20f, CARBON_ACCENT, bold = true)
            }
            c.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))
            c.addTo(label(theme.description, 14f, GRAY), 6)
            c.addTo(
                label(if (active) "✓ Применена" else "Нажмите, чтобы применить", 13f,
                    if (active) GREEN else GRAY, bold = true), 8
            )
            c.setOnClickListener {
                if (active) {
                    toast("Тема «${theme.title}» уже применена")
                } else {
                    prefs.theme = theme
                    toast("Тема «${theme.title}» применена")
                    showTab(1)
                }
            }
            col.addTo(c, 14)
        }

        return col
    }

    // ---------------------------------------------------------------- fonts

    private fun buildFontsPage(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addTo(label("Шрифты", 20f, WHITE, bold = true), 0)
        col.addTo(label("Шрифт букв на клавишах.", 14f, GRAY), 6)

        val selected = prefs.fontIndex.coerceIn(0, Fonts.ALL.lastIndex)
        Fonts.ALL.forEachIndexed { idx, font ->
            val c = card(idx == selected, idx * 0.12f)
            c.addView(label(font.title, 13f, GRAY, bold = true))
            val sample = label("Қазақша · Русский · English 0123", 18f, WHITE).apply {
                typeface = Fonts.typeface(idx)
            }
            c.addTo(sample, 6)
            c.setOnClickListener {
                prefs.fontIndex = idx
                toast("Шрифт «${font.title}» применён")
                showTab(2)
            }
            col.addTo(c, 12)
        }
        return col
    }

    // ---------------------------------------------------------------- languages

    private fun buildLanguagesPage(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addTo(label("Языки", 20f, WHITE, bold = true), 0)
        col.addTo(label("Языки раскладки. Переключение — по клавише пробела.", 14f, GRAY), 6)

        val current = prefs.lang
        Lang.values().forEachIndexed { i, lang ->
            val c = card(lang == current, i * 0.15f)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(
                label(lang.shortName, 18f, WHITE, bold = true).apply { minWidth = dp(64) }
            )
            row.addView(label(lang.fullName, 15f, GRAY))
            c.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            c.setOnClickListener {
                prefs.lang = lang
                toast("Основной язык: ${lang.fullName}")
                showTab(3)
            }
            col.addTo(c, 12)
        }

        // Заготовка для новых языков
        val add = card(false, 0f)
        add.addView(label("＋ Добавить язык", 16f, GRAY, bold = true))
        add.addTo(label("Скоро", 13f, GRAY), 4)
        add.setOnClickListener { toast("Добавление языков появится в следующих версиях") }
        col.addTo(add, 12)

        return col
    }

    // ---------------------------------------------------------------- stickers

    private fun buildStickersPage(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addTo(label("Стикеры", 20f, WHITE, bold = true), 0)
        col.addTo(
            label(
                "Здесь будут ваши стикеры. Добавьте свои картинки — они появятся на клавиатуре.",
                14f, GRAY
            ), 6
        )

        val slots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        repeat(4) {
            val slot = TextView(this).apply {
                text = "＋"
                setTextColor(GRAY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(FIELD)
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), LINE, dp(5).toFloat(), dp(4).toFloat())
                }
            }
            slots.addView(slot, LinearLayout.LayoutParams(0, dp(68), 1f).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
            })
        }
        col.addTo(slots, 16)

        col.addTo(neonButton("＋ Добавить стикер", 0.1f) {
            toast("Добавление своих стикеров появится в следующих версиях")
        }, 16)

        return col
    }
}
