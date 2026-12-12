package com.dragon.keyboard

/**
 * Встроенный словарь для свайп-ввода. Расширяемый: addWords(lang, список).
 *
 * Путь свайпа состоит из букв на самих клавишах. Казахские буквы (ә, і, ң, ғ, ү, ұ, қ, ө, һ)
 * отдельных клавиш не имеют, поэтому при сравнении они приводятся к базовым буквам
 * (ә -> а, і -> и, ...), а в текст вставляется настоящее слово.
 */
object SwipeDictionary {

    private class Entry(val word: String, val norm: String)

    private val NORMALIZE: Map<Char, Char> = mapOf(
        'ә' to 'а', 'і' to 'и', 'ң' to 'н', 'ғ' to 'г', 'ү' to 'у',
        'ұ' to 'у', 'қ' to 'к', 'ө' to 'о', 'һ' to 'х', 'ё' to 'е'
    )

    private val entries: MutableMap<Lang, MutableList<Entry>> = mutableMapOf()
    private val known: MutableMap<Lang, MutableSet<String>> = mutableMapOf()

    private fun s(x: String): List<String> = x.split(" ").filter { it.isNotEmpty() }

    private fun normalize(w: String): String {
        val sb = StringBuilder(w.length)
        for (ch in w.lowercase()) sb.append(NORMALIZE[ch] ?: ch)
        return sb.toString()
    }

    /** Добавляет слова в словарь языка (дубликаты игнорируются) */
    @Synchronized
    fun addWords(lang: Lang, words: List<String>) {
        val list = entries.getOrPut(lang) { mutableListOf() }
        val set = known.getOrPut(lang) { mutableSetOf() }
        for (raw in words) {
            val w = raw.trim().lowercase()
            if (w.length < 2 || !set.add(w)) continue
            list.add(Entry(w, normalize(w)))
        }
    }

    init {
        addWords(
            Lang.KK,
            s(
                "сәлем қалай қалайсың жақсы рахмет иә жоқ дос бүгін ертең керемет үй жұмыс неге қайда " +
                    "бар мен сен ол біз сіз болады келеді барамын айт көр жаз оқы тамақ су нан ана әке бала " +
                    "достар уақыт күн түн таң кеш махаббат өмір қазақстан " +
                    "сағат мектеп кітап қала ауыл көктем күз қыс аға апа ата әже бақыт қуаныш көмек " +
                    "өтінемін кешіріңіз сүйемін таңертең жақсымын қайырлы сәтті тамаша керек болмайды"
            )
        )
        addWords(
            Lang.RU,
            s(
                "привет как дела хорошо спасибо да нет друг сегодня завтра отлично дом работа почему где " +
                    "ты мы вы он она будет идти делать пока хочу можно сейчас время день ночь утро вечер " +
                    "любовь жизнь " +
                    "здравствуйте пожалуйста извини давай нормально вчера конечно потом если когда тоже " +
                    "очень нужно деньги семья друзья мама папа брат сестра телефон сообщение погода музыка " +
                    "договорились подожди спокойной доброе"
            )
        )
        addWords(
            Lang.EN,
            s(
                "hello how are you good thanks yes no friend today tomorrow great home work why where we " +
                    "they will go see what time day night love life ok please sorry " +
                    "the and for with that this have from when morning okay phone message music yesterday " +
                    "welcome later maybe really world"
            )
        )
    }

    /**
     * Подбирает слово по пути свайпа.
     * Условия: первая и последняя буквы совпадают, остальные буквы слова встречаются в пути по порядку.
     * Из подходящих выбирается самое длинное (как в эталоне).
     */
    @Synchronized
    fun decode(lang: Lang, rawPath: List<String>): String? {
        if (rawPath.size < 2) return null
        // Казахские буквы на клавишах (ә, қ, ң...) приводятся к базовым так же, как слова словаря
        val path = rawPath.map { normalize(it) }
        val first = path.first().firstOrNull() ?: return null
        val last = path.last().firstOrNull() ?: return null

        var best: String? = null
        var bestScore = Float.MAX_VALUE

        for (e in entries[lang].orEmpty()) {
            val n = e.norm
            if (n.first() != first || n.last() != last) continue

            var i = 0
            for (p in path) {
                if (i < n.length && p.isNotEmpty() && p[0] == n[i]) i++
            }
            if (i < n.length) continue

            val score = path.size - n.length - n.length * 0.1f
            if (score < bestScore) {
                bestScore = score
                best = e.word
            }
        }
        return best
    }
}
