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
 * @param alts      варианты для всплывающего окна при долгом нажатии (окно с выбором)
 * @param swipeable участвует ли в свайп-вводе (только буквы)
 * @param hold      символ, который вставляется СРАЗУ при долгом нажатии (без окна), как цифры
 *                  на верхнем ряду в Samsung; на клавише рисуется маленькой подсказкой
 */
data class KeySpec(
    val type: KeyType,
    val base: String = "",
    val weight: Float = 1f,
    val style: KeyStyle = KeyStyle.NORMAL,
    val alts: List<String> = emptyList(),
    val swipeable: Boolean = false,
    val hold: String? = null
)

object Layouts {

    /**
     * Казахские буквы вынесены НАРУЖУ отдельным рядом над основными (как в Samsung Keyboard):
     * печатаются одним нажатием. Цифры 1..9 лежат на долгом нажатии этого ряда.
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

    private fun letter(c: String, weight: Float = 1f, hold: String? = null): KeySpec = KeySpec(
        type = KeyType.CHAR,
        base = c,
        weight = weight,
        swipeable = true,
        hold = hold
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

    /** Ряд цифр 1..0 над буквами (включается в настройках; в казахской раскладке не используется) */
    private fun numberRow(): List<KeySpec> =
        "1234567890".map { KeySpec(KeyType.CHAR, it.toString(), style = KeyStyle.NUMBER_ROW) }

    private fun letterRows(lang: Lang): List<List<KeySpec>> = when (lang) {
        Lang.KK -> listOf(
            // 1..9 на долгом нажатии казахского ряда, 0 - на долгом нажатии "й"
            KZ_ROW.mapIndexed { i, c -> letter(c, KZ_KEY_WEIGHT, hold = (i + 1).toString()) },
            RU_ROW1.mapIndexed { i, c -> letter(c, hold = if (i == 0) "0" else null) },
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
     * Рисуется ли отдельный ряд цифр 1..0.
     * В казахской раскладке он НИКОГДА не добавляется: цифры лежат на долгом нажатии
     * верхнего ряда и в ?123, иначе клавиатура становилась выше, чем в ru и en.
     */
    fun hasNumberRow(lang: Lang, layer: Layer, showNumberRow: Boolean): Boolean =
        layer == Layer.LETTERS && showNumberRow && lang != Lang.KK

    /**
     * Полная раскладка: все ряды сверху вниз, включая нижний.
     * @param showNumberRow добавлять ли ряд цифр (только на слое букв и не в kk)
     */
    fun rows(lang: Lang, layer: Layer, showNumberRow: Boolean): List<List<KeySpec>> {
        val body: List<List<KeySpec>> = when (layer) {
            Layer.LETTERS -> {
                val letters = letterRows(lang)
                if (hasNumberRow(lang, layer, showNumberRow)) listOf(numberRow()) + letters else letters
            }
            Layer.SYMBOLS -> symbolRows()
            Layer.CALC -> calcRows()
        }
        return body + listOf(bottomRow(layer))
    }

    /**
     * Эталон высоты: раскладка ru с теми же настройками.
     * KeyboardView подгоняет сумму высот рядов любого языка под сумму высот этого эталона,
     * поэтому kk (на один ряд больше) получает ту же общую высоту, что ru и en.
     */
    fun referenceRows(layer: Layer, showNumberRow: Boolean): List<List<KeySpec>> =
        rows(Lang.RU, layer, showNumberRow)

    /** Нужно ли заменять выбранную букву на заглавную при Shift/Caps */
    fun applyCase(text: String, upper: Boolean): String = if (upper) text.uppercase() else text
}
