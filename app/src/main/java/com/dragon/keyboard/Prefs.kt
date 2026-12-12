package com.dragon.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import org.json.JSONArray

/** Режим одной руки */
enum class HandMode(val code: String, val title: String, val widthFraction: Float) {
    LEFT("l", "Слева", 0.82f),
    FULL("f", "Полная", 1f),
    RIGHT("r", "Справа", 0.82f);

    companion object {
        fun fromCode(c: String?): HandMode = values().firstOrNull { it.code == c } ?: FULL
    }
}

/**
 * Темы клавиатуры. id хранится в SharedPreferences и совпадает с id в списке тем MainActivity.
 * Чтобы добавить новую тему — достаточно дописать элемент сюда.
 */
enum class KbTheme(val id: String, val title: String, val description: String) {
    DRAGON_RGB(
        "dragon_rgb",
        "Dragon RGB",
        "Тёмный металлик, неоновый дракон и переливающаяся RGB-подсветка клавиш."
    ),
    COSMOS_NEON(
        "cosmos_neon",
        "Cosmos Neon",
        "Глубокий космос, фиолетово-синяя туманность, мерцающие звёзды и неоновые техно-клавиши."
    ),
    CARBON_RED(
        "carbon_red",
        "Carbon Red",
        "Тёмный карбон, красные акценты, стальные функциональные клавиши и плавный след нажатий."
    );

    /** Дракон на верхней панели показывается только в теме Dragon RGB */
    val hasDragon: Boolean get() = this == DRAGON_RGB

    /** Постоянное RGB-переливание цветов только в теме Dragon RGB */
    val hasRgbCycle: Boolean get() = this == DRAGON_RGB

    companion object {
        fun fromId(id: String?): KbTheme = values().firstOrNull { it.id == id } ?: DRAGON_RGB
    }
}

/** Доступные шрифты (системные семейства Android, без внешних файлов) */
data class FontOption(val title: String, val family: String, val style: Int = Typeface.BOLD)

object Fonts {
    val ALL = listOf(
        FontOption("Стандарт", "sans-serif"),
        FontOption("Средний", "sans-serif-medium", Typeface.NORMAL),
        FontOption("Узкий", "sans-serif-condensed"),
        FontOption("Чёрный", "sans-serif-black", Typeface.NORMAL),
        FontOption("Моно", "monospace"),
        FontOption("Антиква", "serif")
    )

    fun typeface(index: Int): Typeface {
        val f = ALL[index.coerceIn(0, ALL.lastIndex)]
        return Typeface.create(Typeface.create(f.family, Typeface.NORMAL), f.style)
    }
}

/**
 * Все настройки и списки пользователя в SharedPreferences.
 * Списки (недавние смайлы, "Мои", стикеры, журнал, буфер) хранятся как JSON-массивы строк.
 */
class Prefs(context: Context) {

    companion object {
        const val KEY_HEIGHT_MIN = 32
        const val KEY_HEIGHT_MAX = 48
        const val REPEAT_MIN = 10
        const val REPEAT_MAX = 100
        const val MAX_RECENT = 24
        const val MAX_HISTORY = 40
        const val MAX_CLIPS = 40
        const val MAX_MINE_LEN = 24
        const val MAX_STICKERS = 30
        const val MAX_STICKER_LEN = 40
        const val MAX_CLIP_LEN = 2_000

        private const val FILE = "dragon_keyboard_prefs"
    }

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ---------------- Простые настройки ----------------

    var lang: Lang
        get() = Lang.fromCode(sp.getString("lang", Lang.RU.code))
        set(v) = sp.edit().putString("lang", v.code).apply()

    var hand: HandMode
        get() = HandMode.fromCode(sp.getString("hand", HandMode.FULL.code))
        set(v) = sp.edit().putString("hand", v.code).apply()

    /** Выбранная тема клавиатуры (по умолчанию Dragon RGB) */
    var theme: KbTheme
        get() = KbTheme.fromId(sp.getString("theme", KbTheme.DRAGON_RGB.id))
        set(v) = sp.edit().putString("theme", v.id).apply()

    var fontIndex: Int
        get() = sp.getInt("font", 0).coerceIn(0, Fonts.ALL.lastIndex)
        set(v) = sp.edit().putInt("font", v).apply()

    var sound: Boolean
        get() = sp.getBoolean("sound", true)
        set(v) = sp.edit().putBoolean("sound", v).apply()

    var vibration: Boolean
        get() = sp.getBoolean("vib", true)
        set(v) = sp.edit().putBoolean("vib", v).apply()

    var fx: Boolean
        get() = sp.getBoolean("fx", true)
        set(v) = sp.edit().putBoolean("fx", v).apply()

    var swipeInput: Boolean
        get() = sp.getBoolean("swipe", true)
        set(v) = sp.edit().putBoolean("swipe", v).apply()

    var numberRow: Boolean
        get() = sp.getBoolean("nums", true)
        set(v) = sp.edit().putBoolean("nums", v).apply()

    /** Автоматически сохранять в буфер клавиатуры всё, что скопировано в системный буфер */
    var autoSaveClips: Boolean
        get() = sp.getBoolean("autoclip", true)
        set(v) = sp.edit().putBoolean("autoclip", v).apply()

    /** Высота обычной клавиши в dp (32..48) */
    var keyHeightDp: Int
        get() = sp.getInt("kh", 38).coerceIn(KEY_HEIGHT_MIN, KEY_HEIGHT_MAX)
        set(v) = sp.edit().putInt("kh", v.coerceIn(KEY_HEIGHT_MIN, KEY_HEIGHT_MAX)).apply()

    /** Сколько раз отправлять текст в режиме "Повтор" */
    var repeatCount: Int
        get() = sp.getInt("rep", 20).coerceIn(REPEAT_MIN, REPEAT_MAX)
        set(v) = sp.edit().putInt("rep", v.coerceIn(REPEAT_MIN, REPEAT_MAX)).apply()

    // ---------------- Списки ----------------

    private fun readList(key: String, default: List<String>): List<String> {
        val raw = sp.getString(key, null) ?: return default
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        } catch (e: Exception) {
            default
        }
    }

    private fun writeList(key: String, list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        sp.edit().putString(key, arr.toString()).apply()
    }

    /** Недавние смайлы */
    var recentEmoji: List<String>
        get() = readList("recent", listOf("💯", "🔥", "😂", "🥳", "😎", "🫡", "✨", "🐾", "🛸", "⛧", "₸"))
        set(v) = writeList("recent", v)

    /** Вкладка смайлов "Мои" */
    var mineEmoji: List<String>
        get() = readList("mine", listOf("⭐", "💯", "👽", "⛧"))
        set(v) = writeList("mine", v)

    /** Вкладка смайлов "Стикеры" (пока текстовые стикеры) */
    var stickers: List<String>
        get() = readList("stickers", emptyList())
        set(v) = writeList("stickers", v)

    /** Журнал отправленных сообщений */
    var history: List<String>
        get() = readList("history", emptyList())
        set(v) = writeList("history", v)

    /** Сохранённые шаблоны буфера обмена */
    var savedClips: List<String>
        get() = readList("clips", emptyList())
        set(v) = writeList("clips", v)

    // ---------------- Удобные операции ----------------

    /** Поднимает смайл в начало "Недавних" без дубликатов */
    fun pushRecent(e: String) {
        recentEmoji = (listOf(e) + recentEmoji.filter { it != e }).take(MAX_RECENT)
    }

    /**
     * Добавляет в "Мои". Возвращает false, если текст пустой или длиннее MAX_MINE_LEN символов.
     * Длина считается в кодовых точках, чтобы эмодзи не считались за два.
     */
    fun addMine(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.codePointCount(0, t.length) > MAX_MINE_LEN) return false
        mineEmoji = listOf(t) + mineEmoji.filter { it != t }
        return true
    }

    /** Добавляет сообщение в журнал (новые сверху, без дубликатов) */
    fun pushHistory(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        history = (listOf(t) + history.filter { it != t }).take(MAX_HISTORY)
    }

    /**
     * Добавляет в "Стикеры". Возвращает false, если текст пустой, длиннее MAX_STICKER_LEN символов
     * (в кодовых точках) или список уже полон (MAX_STICKERS).
     */
    fun addSticker(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.codePointCount(0, t.length) > MAX_STICKER_LEN) return false
        val cur = stickers
        if (t !in cur && cur.size >= MAX_STICKERS) return false
        stickers = listOf(t) + cur.filter { it != t }
        return true
    }

    /**
     * Сохраняет текст в буфер (до MAX_CLIPS записей, новые сверху, без дубликатов).
     * Слишком длинный текст (больше MAX_CLIP_LEN символов) не сохраняется.
     * Возвращает true, если запись добавлена или поднята наверх.
     */
    fun pushClip(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > MAX_CLIP_LEN) return false
        val cur = savedClips
        if (cur.firstOrNull() == t) return true
        savedClips = (listOf(t) + cur.filter { it != t }).take(MAX_CLIPS)
        return true
    }

    /** Сохраняет скопированный текст, только если включено автосохранение */
    fun autoPushClip(text: CharSequence?): Boolean {
        if (!autoSaveClips || text == null) return false
        return pushClip(text.toString())
    }
}
