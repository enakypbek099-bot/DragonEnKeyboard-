package com.dragon.keyboard

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/**
 * Главный сервис клавиатуры. Связывает:
 *  - KeyboardView (верхняя панель + клавиши),
 *  - EmojiPanel (смайлы),
 *  - Panels (плеер, буфер, журнал, повтор, настройки),
 *  - Calculator (кнопка «=» в слое калькулятора),
 *  - VoiceInput (микрофон),
 *  - звук, вибро и Toast.
 *
 * Одновременно виден только один из трёх экранов под верхней панелью:
 * клавиши, смайлы или панель. Верхняя панель с драконом остаётся всегда.
 */
class DragonImeService :
    InputMethodService(),
    KeyboardView.Listener,
    EmojiPanel.Listener,
    Panels.Listener {

    private enum class Screen { KEYS, EMOJI, PANEL }

    private companion object {
        /** Пауза между отправками в режиме «Повтор» */
        const val REPEAT_STEP_MS = 60L

        /** Сколько символов вокруг курсора читаем для полного текста поля */
        const val FIELD_LIMIT = 10_000

        /** Сколько символов перед курсором читаем для калькулятора */
        const val CALC_LOOKBACK = 1_000

        const val BG = 0xFF050506.toInt()
    }

    private lateinit var prefs: Prefs
    private lateinit var keyboard: KeyboardView
    private lateinit var emoji: EmojiPanel
    private lateinit var panels: Panels
    private lateinit var voice: VoiceInput
    private lateinit var click: ClickSound

    private val handler = Handler(Looper.getMainLooper())
    private var screen = Screen.KEYS
    private var currentTop: TopButton? = null
    private var toastRef: Toast? = null
    private var voiceComposing = false
    private var mineFromSelection = false

    private val vibrator: Vibrator? by lazy {
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (v != null && v.hasVibrator()) v else null
        } catch (e: Exception) {
            null
        }
    }

    // Состояние режима «Повтор»
    private var repeatText = ""
    private var repeatRemaining = 0
    private var repeatTotal = 0

    private val repeatStep = object : Runnable {
        override fun run() {
            if (repeatRemaining <= 0) return
            currentInputConnection?.commitText(repeatText, 1)
            doEnter(false)
            repeatRemaining--
            if (repeatRemaining > 0) {
                handler.postDelayed(this, REPEAT_STEP_MS)
            } else {
                toast("Отправлено ×$repeatTotal ✓")
            }
        }
    }

    // ------------------------------------------------------------------
    // Жизненный цикл
    // ------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        click = ClickSound()
        voice = VoiceInput(this, object : VoiceInput.Listener {
            override fun onVoiceState(active: Boolean) {
                if (::keyboard.isInitialized) keyboard.micActive = active
            }

            override fun onVoicePartial(text: String) {
                currentInputConnection?.setComposingText(text, 1)
                voiceComposing = true
            }

            override fun onVoiceResult(text: String) {
                // commitText заменяет composing-текст промежуточного результата
                currentInputConnection?.commitText("$text ", 1)
                voiceComposing = false
            }

            override fun onVoiceMessage(message: String) {
                clearVoiceComposing()
                toast(message)
            }
        })
        voice.lang = prefs.lang
    }

    override fun onCreateInputView(): View {
        keyboard = KeyboardView(this, prefs)
        emoji = EmojiPanel(this, prefs, keyboard.theme)
        panels = Panels(this, prefs, keyboard.theme)

        keyboard.listener = this
        emoji.listener = this
        panels.listener = this

        emoji.visibility = View.GONE
        panels.visibility = View.GONE
        screen = Screen.KEYS
        currentTop = null

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        val lp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        root.addView(keyboard, lp())
        root.addView(emoji, lp())
        root.addView(panels, lp())
        return root
    }

    /** Клавиатура рисуется своим View: полноэкранный режим в ландшафте не нужен */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (!::keyboard.isInitialized) return
        if (!restarting) {
            showKeys()
            val cls = (info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
            keyboard.setLayer(
                if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) Layer.SYMBOLS
                else Layer.LETTERS
            )
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        cancelRepeat()
        voice.cancel()
        clearVoiceComposing()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        cancelRepeat()
        voice.destroy()
        click.release()
        toastRef?.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Переключение экранов
    // ------------------------------------------------------------------

    private fun showKeys() {
        emoji.close()
        panels.close()
        emoji.visibility = View.GONE
        panels.visibility = View.GONE
        keyboard.setShowKeys(true)
        keyboard.activePanel = null
        currentTop = null
        screen = Screen.KEYS
    }

    private fun showEmoji() {
        val h = keyboard.keysAreaHeightPx()
        panels.close()
        panels.visibility = View.GONE
        keyboard.setShowKeys(false)
        keyboard.activePanel = null
        currentTop = null
        emoji.setPanelHeight(h)
        emoji.visibility = View.VISIBLE
        emoji.open()
        screen = Screen.EMOJI
    }

    private fun showPanel(button: TopButton, mode: Panels.Mode) {
        val h = keyboard.keysAreaHeightPx()
        emoji.close()
        emoji.visibility = View.GONE
        keyboard.setShowKeys(false)
        keyboard.activePanel = button
        currentTop = button
        panels.setPanelHeight(h)
        panels.visibility = View.VISIBLE
        panels.open(mode)
        screen = Screen.PANEL
    }

    // ------------------------------------------------------------------
    // Работа с полем ввода
    // ------------------------------------------------------------------

    private fun commit(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    /** Стирание: выделенный фрагмент целиком, иначе один символ (через DEL, как обычные клавиатуры) */
    private fun deleteBack() {
        val ic = currentInputConnection ?: return
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
    }

    private fun selectedText(): String =
        currentInputConnection?.getSelectedText(0)?.toString().orEmpty()

    /** Весь текст поля: до курсора + после курсора */
    private fun fullText(): String {
        val ic = currentInputConnection ?: return ""
        val before = ic.getTextBeforeCursor(FIELD_LIMIT, 0) ?: ""
        val after = ic.getTextAfterCursor(FIELD_LIMIT, 0) ?: ""
        return "$before$after"
    }

    /** Полностью очищает поле ввода */
    private fun clearField() {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        ic.performContextMenuAction(android.R.id.selectAll)
        ic.commitText("", 1)
        ic.deleteSurroundingText(FIELD_LIMIT, FIELD_LIMIT)
        ic.endBatchEdit()
    }

    private fun clearVoiceComposing() {
        if (voiceComposing) {
            currentInputConnection?.let {
                it.setComposingText("", 1)
                it.finishComposingText()
            }
            voiceComposing = false
        }
    }

    /** Поля с паролями и режим «без обучения» в журнал не попадают */
    private fun isPrivateField(): Boolean {
        val ei = currentInputEditorInfo ?: return true
        if ((ei.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return true
        val cls = ei.inputType and InputType.TYPE_MASK_CLASS
        val variation = ei.inputType and InputType.TYPE_MASK_VARIATION
        if (cls == InputType.TYPE_CLASS_TEXT) {
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        }
        if (cls == InputType.TYPE_CLASS_NUMBER) {
            return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        return false
    }

    private fun recordHistory(text: String) {
        if (isPrivateField()) return
        prefs.pushHistory(text)
    }

    /**
     * Enter: если у поля есть действие (Отправить, Найти, Перейти, Готово), выполняем его,
     * иначе вставляем перевод строки. Перед действием текст поля сохраняется в журнал.
     */
    private fun doEnter(record: Boolean) {
        val ic = currentInputConnection ?: return
        val ei = currentInputEditorInfo
        if (ei == null || (ei.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_NULL) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            return
        }
        if (ei.actionLabel != null) {
            if (record) recordHistory(fullText())
            ic.performEditorAction(ei.actionId)
            return
        }
        val noAction = (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val action = ei.imeOptions and EditorInfo.IME_MASK_ACTION
        if (noAction || action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            if (record) recordHistory(fullText())
            ic.performEditorAction(action)
        }
    }

    private fun cancelRepeat() {
        handler.removeCallbacks(repeatStep)
        repeatRemaining = 0
    }

    // ------------------------------------------------------------------
    // Звук, вибро, Toast
    // ------------------------------------------------------------------

    override fun onKeyFeedback() {
        if (prefs.sound) click.play()
        if (prefs.vibration) vibrate()
    }

    private fun vibrate() {
        val v = vibrator ?: return
        try {
            v.vibrate(VibrationEffect.createOneShot(10L, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
            // вибромотор недоступен
        }
    }

    override fun onToast(message: String) {
        toast(message)
    }

    private fun toast(message: String) {
        toastRef?.cancel()
        toastRef = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    // ------------------------------------------------------------------
    // KeyboardView.Listener
    // ------------------------------------------------------------------

    override fun onCommitText(text: String) {
        commit(text)
    }

    override fun onBackspace() {
        deleteBack()
    }

    override fun onEnter() {
        doEnter(true)
    }

    override fun onEmojiKey() {
        if (screen == Screen.EMOJI) showKeys() else showEmoji()
    }

    override fun onMicKey() {
        onKeyFeedback()
        voice.lang = keyboard.lang
        voice.toggle()
    }

    /** «=» в калькуляторе: считает пример перед курсором и заменяет его результатом */
    override fun onEquals() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(CALC_LOOKBACK, 0) ?: ""
        when (val r = Calculator.solve(before)) {
            is Calculator.Outcome.Success -> {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(r.deleteBefore, 0)
                ic.commitText(r.insert, 1)
                ic.endBatchEdit()
                toast(r.toast)
            }
            is Calculator.Outcome.Failure -> toast(r.message)
        }
    }

    /** CLR в калькуляторе очищает всё поле (как в эталоне) */
    override fun onClear() {
        clearField()
    }

    override fun onTopButton(button: TopButton) {
        // CALC: слой уже переключил сам KeyboardView, нужно только вернуть клавиши
        if (button == TopButton.CALC) {
            showKeys()
            return
        }
        val mode = Panels.modeFor(button) ?: return
        if (screen == Screen.PANEL && currentTop == button) showKeys() else showPanel(button, mode)
    }

    override fun onLanguageChanged(lang: Lang) {
        prefs.lang = lang
        voice.lang = lang
        showKeys()
        toast(lang.fullName)
    }

    override fun onLayerChanged(layer: Layer) {
        // Слой калькулятора/символов не требует действий сервиса
    }

    // ------------------------------------------------------------------
    // EmojiPanel.Listener
    // ------------------------------------------------------------------

    override fun onEmojiPicked(value: String) {
        commit(value)
    }

    override fun onEmojiBackspace() {
        deleteBack()
    }

    override fun onEmojiClose() {
        showKeys()
    }

    /** Текст для «Мои»: выделенный фрагмент, а если его нет, то всё поле */
    override fun takeMineText(): String {
        val sel = selectedText()
        mineFromSelection = sel.isNotEmpty()
        return if (mineFromSelection) sel else fullText()
    }

    override fun onMineSaved() {
        if (mineFromSelection) commit("") else clearField()
        mineFromSelection = false
    }

    // ------------------------------------------------------------------
    // Panels.Listener
    // ------------------------------------------------------------------

    override fun onPanelInsert(text: String) {
        commit(text)
    }

    override fun onPanelBackspace() {
        deleteBack()
    }

    override fun onPanelClose() {
        showKeys()
    }

    /** Для буфера и повтора: выделенный текст, а если его нет, то всё поле */
    override fun fieldText(): String {
        val sel = selectedText()
        return if (sel.isNotEmpty()) sel else fullText()
    }

    /** «Повтор»: очищаем поле, затем N раз вставляем текст и выполняем Enter */
    override fun onRepeatSend(text: String, count: Int) {
        if (repeatRemaining > 0) {
            toast("Повтор уже идёт")
            return
        }
        recordHistory(text)
        clearField()
        repeatText = text
        repeatTotal = count
        repeatRemaining = count
        handler.post(repeatStep)
    }

    override fun onSettingsChanged() {
        keyboard.applyPrefs()
        emoji.applyPrefs()
    }
}

/**
 * Короткий «клик» клавиши, как в эталоне: треугольная волна 520 -> 150 Гц за 50 мс с затуханием.
 * Генерируется один раз в статический AudioTrack и проигрывается заново при каждом нажатии.
 * Громкость идёт по системному звуку касаний (при беззвучном режиме клика нет).
 */
private class ClickSound {

    private var track: AudioTrack? = null

    init {
        try {
            val rate = 22_050
            val n = rate * 50 / 1000
            val buf = ShortArray(n)
            var phase = 0.0
            for (i in 0 until n) {
                val t = i.toDouble() / n
                val freq = 520.0 * (150.0 / 520.0).pow(t)
                phase += freq / rate
                val frac = phase - floor(phase)
                val tri = 4.0 * abs(frac - 0.5) - 1.0
                val env = 0.0167.pow(t)
                buf[i] = (tri * env * 0.3 * Short.MAX_VALUE).toInt().toShort()
            }
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(n * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            t.write(buf, 0, n)
            track = t
        } catch (e: Exception) {
            track = null
        }
    }

    fun play() {
        val t = track ?: return
        try {
            t.stop()
            t.reloadStaticData()
            t.play()
        } catch (e: Exception) {
            // звук недоступен: клавиатура работает без него
        }
    }

    fun release() {
        try {
            track?.release()
        } catch (e: Exception) {
            // уже освобождён
        }
        track = null
    }
}
