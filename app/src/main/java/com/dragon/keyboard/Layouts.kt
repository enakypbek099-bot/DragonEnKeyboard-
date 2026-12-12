package com.dragon.keyboard

/** Языки клавиатуры */
enum class Lang(val code: String, val shortName: String, val fullName: String, val speechTag: String) {
    KK("kk", "ҚАЗ", "Қазақша", "kk-KZ"),
    RU("ru", "РУС", "Русский", "ru-RU"),
    EN("en", "ENG", "English", "en-US");

    /** Следующий язык по кругу: РУС -> ҚАЗ -> ENG -> РУС (как в эталоне) */
    fun next(): Lang = when (this) {
        RU -> KK
        KK -> EN
        EN -> RU
    }

    companion object {
        fun fromCode(code: String?): Lang = values().firstOrNull { it.code == code } ?: RU
    }
}

/** Слои клавиатуры */
enum class Layer { LETTERS, SYMBOLS, CALC }

/** Тип действия клавиши */
enum class KeyType {
    CHAR,       // вставляет текст
    SHIFT,
    BACKSPACE,
    CLEAR,      // CLR в калькуляторе
    EQUALS,     // = в калькуляторе
    LAYER,      // ?123 / АБВ
    EMOJI,
    MIC,
    SPACE,
    ENTER
}

/** Внешний вид клавиши */
enum class KeyStyle {
    NORMAL,
    SMALL,       // служебные клавиши (шрифт поменьше)
    ACCENT,      // Enter и "="
    NUMBER_ROW,  // низкий ряд цифр
    SPACE        // пробел с названием языка
}

/**
 * Описание одной клавиши.
 * @param base      базовый символ (строчная буква или знак); для служебных клавиш пустая строка
 * @param weight    относительная ширина в ряду
 * @param alts      символы для долгого нажатия (сейчас не используются: казахские буквы вынесены на экран)
 * @param swipeable участвует ли в свайп-вводе (только буквы)
 */
data class KeySpec(
    val type: KeyType,
    val base: String = "",
    val weight: Float = 1f,
    val style: KeyStyle = KeyStyle.NORMAL,
    val alts: List<String> = emptyList(),
    val swipeable: Boolean = false
)

object Layouts {

    /**
     * Казахские буквы вынесены НАРУЖУ отдельным рядом над основными (как в Samsung Keyboard):
     * печатаются одним нажатием, без долгого удержания.
     */
    private val KZ_ROW = "ә і ң ғ ү ұ қ ө һ".split(" ")

    /** Ряд казахских букв по ширине равен ряду из 12 клавиш: 12 / 9 на клавишу */
    private const val KZ_KEY_WEIGHT = 12f / 9f

    private val RU_ROW1 = "й ц у к е н г ш щ з х ъ".split(" ")
    private val RU_ROW2 = "ф ы в а п р о л д ж э".split(" ")
    private val RU_ROW3 = "я ч с м и т ь б ю".split(" ")

    private val EN_ROW1 = "q w e r t y u i o p".split(" ")
    private val EN_ROW2 = "a s d f g h j k l".split(" ")
    private val EN_ROW3 = "z x c v b n m".split(" ")

    private val SYM_ROWS = listOf(
        "1 2 3 4 5 6 7 8 9 0".split(" "),
        "@ # ₸ % & - + ( ) /".split(" "),
        "* \" ' : ; ! ? « »".split(" "),
        "~ $ _ = < > [ ] { } \\ |".split(" ")
    )

    // ---------------------------------------------------------------
    // Конструкторы клавиш
    // ---------------------------------------------------------------

    private fun letter(c: String, weight: Float = 1f): KeySpec = KeySpec(
        type = KeyType.CHAR,
        base = c,
        weight = weight,
        swipeable = true
    )

    private fun sym(c: String, small: Boolean = false): KeySpec = KeySpec(
        type = KeyType.CHAR,
        base = c,
        style = if (small) KeyStyle.SMALL else KeyStyle.NORMAL
    )

    private val shift = KeySpec(KeyType.SHIFT, weight = 1.4f, style = KeyStyle.SMALL)
    private val backspace = KeySpec(KeyType.BACKSPACE, weight = 1.4f, style = KeyStyle.SMALL)

    // ---------------------------------------------------------------
    // Ряды
    // ---------------------------------------------------------------

    /** Ряд цифр 1..0 над буквами (включается в настройках) */
    private fun numberRow(): List<KeySpec> =
        "1234567890".map { KeySpec(KeyType.CHAR, it.toString(), style = KeyStyle.NUMBER_ROW) }

    private fun letterRows(lang: Lang): List<List<KeySpec>> = when (lang) {
        Lang.KK -> listOf(
            KZ_ROW.map { letter(it, KZ_KEY_WEIGHT) },
            RU_ROW1.map { letter(it) },
            RU_ROW2.map { letter(it) },
            listOf(shift) + RU_ROW3.map { letter(it) } + listOf(backspace)
        )
        Lang.RU -> listOf(
            RU_ROW1.map { letter(it) },
            RU_ROW2.map { letter(it) },
            listOf(shift) + RU_ROW3.map { letter(it) } + listOf(backspace)
        )
        Lang.EN -> listOf(
            EN_ROW1.map { letter(it) },
            EN_ROW2.map { letter(it) },
            listOf(shift) + EN_ROW3.map { letter(it) } + listOf(backspace)
        )
    }

    private fun symbolRows(): List<List<KeySpec>> {
        val rows = SYM_ROWS.map { row -> row.map { sym(it) }.toMutableList() }
        // В третьем ряду символов справа стоит стирание
        rows[2].add(backspace)
        return rows
    }

    /**
     * Калькулятор:
     *   CLR ( ) ÷ BK
     *   7 8 9 ×
     *   4 5 6 −
     *   1 2 3 +
     *   , 0 % =
     */
    private fun calcRows(): List<List<KeySpec>> {
        val op = { c: String -> sym(c, small = true) }
        val num = { c: String -> sym(c) }
        return listOf(
            listOf(
                KeySpec(KeyType.CLEAR, "CLR", style = KeyStyle.SMALL),
                op("("), op(")"), op("÷"),
                backspace.copy(weight = 1f)
            ),
            listOf(num("7"), num("8"), num("9"), op("×")),
            listOf(num("4"), num("5"), num("6"), op("−")),
            listOf(num("1"), num("2"), num("3"), op("+")),
            listOf(
                num(","), num("0"), op("%"),
                KeySpec(KeyType.EQUALS, "=", style = KeyStyle.ACCENT)
            )
        )
    }

    /**
     * Нижний ряд: [?123/АБВ] [смайлы] [микрофон] [пробел с названием языка] [.] [Enter]
     */
    private fun bottomRow(layer: Layer): List<KeySpec> = listOf(
        KeySpec(
            KeyType.LAYER,
            base = if (layer == Layer.LETTERS) "?123" else "АБВ",
            weight = 1.3f,
            style = KeyStyle.SMALL
        ),
        KeySpec(KeyType.EMOJI, weight = 1f, style = KeyStyle.SMALL),
        KeySpec(KeyType.MIC, weight = 1f, style = KeyStyle.SMALL),
        KeySpec(KeyType.SPACE, weight = 3.4f, style = KeyStyle.SPACE),
        KeySpec(KeyType.CHAR, ".", weight = 0.8f, style = KeyStyle.SMALL),
        KeySpec(KeyType.ENTER, weight = 1.4f, style = KeyStyle.ACCENT)
    )

    /**
     * Полная раскладка: все ряды сверху вниз, включая нижний.
     * @param showNumberRow добавлять ли ряд цифр (только на слое букв)
     */
    fun rows(lang: Lang, layer: Layer, showNumberRow: Boolean): List<List<KeySpec>> {
        val body: List<List<KeySpec>> = when (layer) {
            Layer.LETTERS -> {
                val letters = letterRows(lang)
                if (showNumberRow) listOf(numberRow()) + letters else letters
            }
            Layer.SYMBOLS -> symbolRows()
            Layer.CALC -> calcRows()
        }
        return body + listOf(bottomRow(layer))
    }

    /** Нужно ли заменять выбранную букву на заглавную при Shift/Caps */
    fun applyCase(text: String, upper: Boolean): String = if (upper) text.uppercase() else text
}
