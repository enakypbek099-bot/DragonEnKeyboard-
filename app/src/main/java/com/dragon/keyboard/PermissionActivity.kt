package com.dragon.keyboard

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings

/**
 * Прозрачная Activity, единственная задача которой показать системный диалог RECORD_AUDIO.
 * Сервис клавиатуры сам диалог показать не может.
 *
 * Объявлена в AndroidManifest (Theme.Translucent.NoTitleBar, singleTask, не в «недавних»),
 * поэтому наследуется от android.app.Activity: AppCompat-тема здесь не нужна.
 *
 * Вызов (из VoiceInput):
 *   PermissionActivity.request(context) { granted -> ... }
 *
 * Если пользователь отказал с «Больше не спрашивать», системный диалог уже не появится:
 * тогда открываются настройки приложения, где разрешение можно включить вручную.
 */
class PermissionActivity : Activity() {

    companion object {
        private const val REQ_AUDIO = 4201

        /** Единственный ожидающий ответа получатель результата */
        private var callback: ((Boolean) -> Unit)? = null

        /** Запросить RECORD_AUDIO; [onResult] вызывается ровно один раз, в главном потоке */
        fun request(context: Context, onResult: (Boolean) -> Unit) {
            callback = onResult
            val i = Intent(context, PermissionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(i)
            } catch (e: Exception) {
                callback = null
                onResult(false)
            }
        }

        /** Сбросить ожидающий колбэк (сервис уничтожается, получатель больше не нужен) */
        fun clearCallback() {
            callback = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            deliver(true)
            return
        }
        // При пересоздании (поворот экрана) диалог уже показан: ждём его результат
        if (savedInstanceState == null) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_AUDIO) return

        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            openAppSettings()
        }
        deliver(granted)
    }

    override fun onDestroy() {
        // Закрыли без ответа (например, системной кнопкой): сообщаем об отказе, чтобы сервис не завис
        val cb = callback
        callback = null
        super.onDestroy()
        cb?.invoke(false)
    }

    private fun deliver(granted: Boolean) {
        val cb = callback
        callback = null
        finish()
        cb?.invoke(granted)
    }

    private fun openAppSettings() {
        try {
            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: Exception) {
            // Нет экрана настроек: пользователь увидит сообщение mic_denied
        }
    }
}
