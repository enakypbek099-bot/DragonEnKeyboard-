package com.dragon.keyboard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat

/**
 * Голосовой ввод через системный SpeechRecognizer (без WebView и внешних библиотек).
 *
 * Одно нажатие на микрофон: старт, повторное: остановка. Распознавание однократное:
 * после фразы микрофон выключается, а текст приходит в [Listener.onVoiceResult].
 * Язык берётся из [lang] (Lang.speechTag: kk-KZ / ru-RU / en-US) и меняется вместе с раскладкой.
 *
 * Если разрешения RECORD_AUDIO нет, открывается прозрачная PermissionActivity с системным
 * диалогом; после ответа распознавание стартует само.
 *
 * Все методы вызываются только из главного потока.
 *
 * Использование в DragonImeService:
 *   val voice = VoiceInput(this, object : VoiceInput.Listener { ... })
 *   KeyboardView.Listener.onMicKey()  ->  voice.lang = keyboardView.lang; voice.toggle()
 *   onVoiceState(active)              ->  keyboardView.micActive = active
 *   onVoicePartial(text)              ->  ic.setComposingText(text, 1)   (необязательно)
 *   onVoiceResult(text)               ->  ic.commitText(text + " ", 1)   (заменит composing)
 *   onVoiceMessage(msg)               ->  Toast
 *   onFinishInputView / onDestroy     ->  voice.cancel() / voice.destroy()
 */
class VoiceInput(
    private val context: Context,
    private val listener: Listener
) {

    interface Listener {
        /** Микрофон включился или выключился (для подсветки клавиши: keyboardView.micActive) */
        fun onVoiceState(active: Boolean)

        /** Промежуточный текст во время речи (можно показывать как composing) */
        fun onVoicePartial(text: String)

        /** Итоговый текст фразы */
        fun onVoiceResult(text: String)

        /** Сообщение пользователю (ошибка или подсказка), показывается Toast-ом */
        fun onVoiceMessage(message: String)
    }

    private companion object {
        /** Жёсткий предел одной сессии прослушивания */
        const val MAX_LISTEN_MS = 30_000L

        /** Сколько ждать результат после ручной остановки, прежде чем сбросить сессию */
        const val STOP_GRACE_MS = 4_000L
    }

    /** Язык распознавания; сервис обновляет при смене раскладки */
    var lang: Lang = Lang.RU

    var isListening = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    /** Номер сессии: колбэки от старых (уже закрытых) сессий игнорируются */
    private var session = 0
    private var destroyed = false
    private var waitingPermission = false
    private var lastPartial = ""

    private val timeout = Runnable { stop() }

    private val forceFinish = Runnable {
        val text = lastPartial
        finish()
        if (text.isNotBlank()) listener.onVoiceResult(text)
    }

    // ------------------------------------------------------------------
    // Публичное управление
    // ------------------------------------------------------------------

    /** Нажатие на клавишу микрофона */
    fun toggle() {
        if (isListening) stop() else start()
    }

    /** Начать прослушивание (при необходимости сначала запросит разрешение) */
    fun start() {
        if (destroyed || isListening || waitingPermission) return
        if (!hasPermission()) {
            requestPermission()
            return
        }
        begin()
    }

    /** Мягкая остановка: распознаватель выдаст то, что успел услышать */
    fun stop() {
        val r = recognizer ?: return
        if (!isListening) return
        handler.removeCallbacks(timeout)
        try {
            r.stopListening()
        } catch (e: Exception) {
            finish()
            return
        }
        handler.removeCallbacks(forceFinish)
        handler.postDelayed(forceFinish, STOP_GRACE_MS)
    }

    /** Жёсткая отмена без результата (клавиатура скрыта, смена поля ввода) */
    fun cancel() {
        waitingPermission = false
        if (isListening || recognizer != null) finish()
    }

    /** Освободить ресурсы (onDestroy сервиса) */
    fun destroy() {
        destroyed = true
        PermissionActivity.clearCallback()
        cancel()
    }

    // ------------------------------------------------------------------
    // Разрешение
    // ------------------------------------------------------------------

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestPermission() {
        waitingPermission = true
        PermissionActivity.request(context) { granted ->
            waitingPermission = false
            if (destroyed) return@request
            if (granted) {
                begin()
            } else {
                listener.onVoiceMessage(context.getString(R.string.mic_denied))
            }
        }
    }

    // ------------------------------------------------------------------
    // Распознавание
    // ------------------------------------------------------------------

    private fun begin() {
        if (destroyed || isListening) return

        val r = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Exception) {
            null
        }
        if (r == null) {
            listener.onVoiceMessage("Распознавание речи недоступно на этом устройстве")
            return
        }

        session++
        val mySession = session
        recognizer = r
        lastPartial = ""

        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) = Unit

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() = Unit

            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                if (mySession != session) return
                val t = firstResult(partialResults)
                if (t.isNotBlank()) {
                    lastPartial = t
                    listener.onVoicePartial(t)
                }
            }

            override fun onResults(results: Bundle?) {
                if (mySession != session) return
                val t = firstResult(results).ifBlank { lastPartial }
                finish()
                if (t.isNotBlank()) {
                    listener.onVoiceResult(t)
                } else {
                    listener.onVoiceMessage("Не расслышал, попробуй ещё раз")
                }
            }

            override fun onError(error: Int) {
                if (mySession != session) return
                val partial = lastPartial
                finish()
                // Тишина или «не понял», но часть фразы уже была: отдаём её, а не теряем
                val soft = error == SpeechRecognizer.ERROR_NO_MATCH ||
                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (soft && partial.isNotBlank()) {
                    listener.onVoiceResult(partial)
                } else {
                    listener.onVoiceMessage(errorMessage(error))
                }
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.speechTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }

        try {
            r.startListening(intent)
        } catch (e: Exception) {
            finish()
            listener.onVoiceMessage("Не удалось запустить распознавание речи")
            return
        }

        setListening(true)
        handler.postDelayed(timeout, MAX_LISTEN_MS)
    }

    /** Закрывает текущую сессию: колбэки больше не придут, распознаватель освобождается */
    private fun finish() {
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(forceFinish)
        session++
        val r = recognizer
        recognizer = null
        lastPartial = ""
        if (r != null) {
            // destroy() прямо внутри колбэка на части устройств приводит к падению
            handler.post {
                try {
                    r.destroy()
                } catch (e: Exception) {
                    // уже освобождён
                }
            }
        }
        setListening(false)
    }

    private fun setListening(v: Boolean) {
        if (isListening != v) {
            isListening = v
            listener.onVoiceState(v)
        }
    }

    private fun firstResult(b: Bundle?): String =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()

    private fun errorMessage(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Не расслышал, попробуй ещё раз"

        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Нет связи: для распознавания нужен интернет"

        SpeechRecognizer.ERROR_AUDIO -> "Ошибка микрофона"

        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> context.getString(R.string.mic_denied)

        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Распознаватель занят, попробуй ещё раз"

        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            "Язык «${lang.fullName}» не поддерживается распознавателем"

        SpeechRecognizer.ERROR_SERVER,
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Сервис распознавания временно недоступен"

        else -> "Распознавание речи недоступно на этом устройстве"
    }
}
