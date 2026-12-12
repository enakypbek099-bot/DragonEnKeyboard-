package com.dragon.keyboard

/**
 * Одна вкладка панели смайлов.
 * @param id       идентификатор вкладки (по нему выбирается иконка)
 * @param items    элементы вкладки (смайлы, символы или каомодзи)
 * @param textMode true для каомодзи: длинные тексты, сетка в 2 колонки
 */
class EmojiPack(val id: String, val items: List<String>, val textMode: Boolean = false)

/**
 * Данные панели смайлов (перенесены из эталона QazaqBoard_Dragon_RGB.html).
 *
 * Порядок вкладок: Недавние (Prefs.recentEmoji) -> смайлы и каомодзи -> Стикеры (Prefs.stickers) ->
 * Мои (Prefs.mineEmoji) -> Символы (священные знаки, руны, орнаменты, знаки и валюты) в самом конце.
 * Иконки вкладок - SVG-пути в системе координат 24x24 (рисуются через Icon / PathParser).
 */
object EmojiData {

    const val ID_RECENT = "rec"
    const val ID_MINE = "mine"
    const val ID_STICKERS = "stk"

    /** Минимальная ширина ячейки обычной сетки, dp (auto-fill из эталона) */
    const val CELL_MIN_DP = 42

    /** Минимальная ширина ячейки вкладки «Стикеры», dp */
    const val STICKER_MIN_DP = 64

    /** Число колонок для вкладки каомодзи */
    const val TEXT_COLUMNS = 2

    private fun sp(s: String): List<String> = s.split(" ").filter { it.isNotEmpty() }

    val PACKS: List<EmojiPack> by lazy {
        listOf(
            // горячее
            EmojiPack(
                "hot",
                sp(
                    "💯 🔥 😂 🤣 😎 🥳 🫡 🫶 ✨ 🤝 🥹 🤩 " +
                    "🙏 🎉 ❤️‍🔥 🇰🇿 💀 👀 🚀 ⚡ 💥 🧠 🤖 👾 " +
                    "🎯 💎 👑 😈 🤡 🥶 🤯 🫠 😭 🗿 🍿 🤌 " +
                    "💅 🦾 🧿"
                )
            ),
            // лица
            EmojiPack(
                "face",
                sp(
                    "😀 😃 😄 😁 😆 😅 🙂 🙃 😉 😊 😇 🥰 " +
                    "😍 😘 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 " +
                    "🤨 😐 😑 😶 😏 😒 🙄 😬 😮‍💨 😌 😔 😴 " +
                    "🤒 🤢 🥵 🥴 😵 🤓 🧐 😕 😟 😮 😲 😳 " +
                    "🥺 😨 😰 😢 😭 😱 😖 😞 😩 😤 😡 🤬 " +
                    "👿 👻 🥲 🫣 🫥"
                )
            ),
            // руки и сердца
            EmojiPack(
                "hand",
                sp(
                    "👍 👎 👏 🙌 🫶 🤝 🙏 ✌️ 🤞 🤟 🤘 👌 " +
                    "🤌 🤏 👈 👉 👆 👇 ☝️ ✋ 🖖 👋 🤙 💪 " +
                    "🫵 🫰 ✍️ 🤳 👊 ✊ ❤️ 🧡 💛 💚 💙 💜 " +
                    "🖤 🤍 💔 💕 💖"
                )
            ),
            // космос и знаки зодиака
            EmojiPack(
                "ufo",
                sp(
                    "🛸 👽 👾 🌌 🪐 ☄️ 🚀 🌠 🌑 🌒 🌓 🌔 " +
                    "🌕 🌙 ⭐ 🌟 💫 ✨ 🔭 🧑‍🚀 🛰️ 🌍 ☀️ ⚛️ " +
                    "🧬 ♈ ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ " +
                    "♓ ⛎ ☿ ♀ ♁ ♂ ♃ ♄ ♅ ♆ ☉ ☽ " +
                    "☾ ✺ ✹ ✷ ⁂"
                )
            ),
            // питомцы
            EmojiPack(
                "pets",
                sp(
                    "🐾 🐱 🐈 🐈‍⬛ 😺 😸 😹 😻 😼 😽 🙀 😿 " +
                    "😾 🐶 🐕 🐩 🐕‍🦺 🦮 🐺 🦊 🦴 🐭 🐹 🐰 " +
                    "🐻 🐼 🐨 🐯 🦁 🐸 🐵 🐔 🐧 🐦 🦉 🦅 " +
                    "🐟 🐠 🐙 🦋 🐝 🐞 🐢 🐍 🦖 🦄 🐉 🐎 " +
                    "🐪 🦌 🐑 🐐 🐄"
                )
            ),
            // игры
            EmojiPack(
                "game",
                sp(
                    "🎲 🎮 🕹️ 🎯 🎰 🧩 ♟️ 🃏 🀄 🎳 🏆 🥇 " +
                    "👑 ⚔️ 🛡️ 🏹 💣 🗡️ ♔ ♕ ♖ ♗ ♘ ♙ " +
                    "♚ ♛ ♜ ♝ ♞ ♟"
                )
            ),
            // магия
            EmojiPack(
                "magic",
                sp(
                    "🔮 🪄 🧿 🪬 🕯️ 📿 🧙 🧚 🌀 🗝️ 🐍 🦉 " +
                    "🌑 🌕 ⛧ ⛤ ⛥ ⛦ ⚝ ⚹ ✡ ☥ ☸ ☬ " +
                    "☫ ☩ ☨ ⚕ ⚚ ⚜ ⚯ ⚭ ⛓ ⸸ ◬ ◭ " +
                    "⏣ ⬟ ⬠ ⎔ ☿ ♄ ♃ ♂ ☉ ♀ ☽"
                )
            ),
            // каомодзи
            EmojiPack(
                "kao",
                listOf(
                    "ʕ•ᴥ•ʔ",
                    "ฅ^•ﻌ•^ฅ",
                    "/ᐠ｡ꞈ｡ᐟ\\",
                    "U・ᴥ・U",
                    "(=^･ω･^=)",
                    "≽^•⩊•≼",
                    "ᓚᘏᗢ",
                    "(づ｡◕‿‿◕｡)づ",
                    "(╯°□°)╯︵ ┻━┻",
                    "┬─┬ノ( º _ ºノ)",
                    "¯\\_(ツ)_/¯",
                    "( ͡° ͜ʖ ͡°)",
                    "ಠ_ಠ",
                    "(ノ◕ヮ◕)ノ*:･ﾟ✧",
                    "٩(◕‿◕)۶",
                    "(☞ﾟヮﾟ)☞",
                    "(⌐■_■)",
                    "(ง •̀_•́)ง",
                    "(╥﹏╥)",
                    "orz",
                    "👽 ═══ 🛸",
                    "~(˘▾˘~)",
                    "(ᵔᴥᵔ)",
                    "ヽ(´▽`)/"
                ),
                textMode = true
            ),
            // священные символы
            EmojiPack(
                "hier",
                sp(
                    "☥ ☯ ☸ ☬ ☫ ☩ ☨ ⚕ ⚚ ⚜ ✡ ⛤ " +
                    "⛧ ⛥ ⛦"
                )
            ),
            // руны
            EmojiPack(
                "rune",
                sp(
                    "ᚠ ᚢ ᚦ ᚨ ᚱ ᚲ ᚷ ᚹ ᚺ ᚾ ᛁ ᛃ " +
                    "ᛇ ᛈ ᛉ ᛊ ᛏ ᛒ ᛖ ᛗ ᛚ ᛜ ᛟ"
                )
            ),
            // орнаменты
            EmojiPack(
                "ornm",
                sp(
                    "✿ ❀ ❁ ✾ ❃ ❋ ✤ ✥ ❂ ☘ ❦ ❧ " +
                    "☙ ✦ ✧ ✪ ✯ ✰ ✶ ✷ ✸ ❖ ◈ ◆ " +
                    "◇ ❈ ❉ ❊ ✺ ❄ ❅ ❆ ☯ ☮ ☪ ♠ " +
                    "♣ ♥ ♦ ♪ ♫ ♬ ✓ ✔ ✗ ✘ ☑ ☒ " +
                    "♛ ♚ ⚑ ❝ ❞ ❛ ❜"
                )
            ),
            // знаки и валюты
            EmojiPack(
                "sign",
                sp(
                    "₸ № ₽ \$ € £ ¥ ₿ ₴ ₹ ¢ © " +
                    "® ™ § ¶ ° ‰ ∞ ≈ ≠ ≤ ≥ ± " +
                    "× ÷ √ ∑ π Ω µ α β γ δ θ " +
                    "λ φ → ← ↑ ↓ ↔ ⇒ ⇔ ➜ ➤ ↻ " +
                    "⌘ ⌥ ⎋ ⏻ █ ▓ ▒ ░ ■ ● ▲ ▼ " +
                    "┌ ┐ └ ┘ ─ │ ╔ ╗ ╚ ╝ ═ ║ " +
                    "☠ ☢ ☣ ⚠ ⚙ « » ‹ › ½ ¼ ¾ " +
                    "² ³"
                )
            )
        )
    }

    /** SVG-пути иконок вкладок (24x24). Для неизвестного id берётся иконка "sign" */
    private val ICON_PATHS: Map<String, String> = mapOf(
        "rec" to "M3 12a9 9 0 1 0 2.6-6.4L3 8M3 3v5h5M12 7v5l3 2",
        "hot" to "M12 22c4 0 7-3 7-7 0-3-2-5-4-8 0 3-2 4-2 4 0-4-2-7-5-9 1 5-4 8-4 13 0 4 3 7 8 7Z",
        "face" to "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0M8 14s1.5 2 4 2 4-2 4-2M9 9h.01M15 9h.01",
        "hand" to "M7 11V5a1.5 1.5 0 0 1 3 0v5-7a1.5 1.5 0 0 1 3 0v7-6a1.5 1.5 0 0 1 3 0v8l1-2a1.7 1.7 0 0 1 3 1l-2 7a5 5 0 0 1-5 4h-1a6 6 0 0 1-5-3l-3-4a1.7 1.7 0 0 1 3-2l1 1",
        "ufo" to "M3 14c1-4 5-7 9-7s8 3 9 7c-4 3-14 3-18 0ZM7 17l-2 3m12-3 2 3M9 11h.01M15 11h.01",
        "pets" to "M8 11c-2-3-5-2-5 1 0 2 2 3 4 2m9-3c2-3 5-2 5 1 0 2-2 3-4 2M8 17c0-3 2-5 4-5s4 2 4 5c0 2-2 4-4 4s-4-2-4-4Z",
        "hier" to "M12 3v18M7 7h10M7 17h10M5 12h14",
        "magic" to "m4 20 12-12 4 4L8 24M16 3l1 3 3 1-3 1-1 3-1-3-3-1 3-1 1-3Z",
        "game" to "M6 9h12a4 4 0 0 1 3.8 5l-1 4a2 2 0 0 1-3.3 1L14 16h-4l-3.5 3a2 2 0 0 1-3.3-1l-1-4A4 4 0 0 1 6 9ZM7 12v4m-2-2h4m7-1h.01M18 15h.01",
        "rune" to "M6 21V4l12 16V4M6 12h12",
        "ornm" to "M12 3c2 4 5 7 9 9-4 2-7 5-9 9-2-4-5-7-9-9 4-2 7-5 9-9Z",
        "sign" to "M12 3v18M3 12h18M5.6 5.6l12.8 12.8m0-12.8L5.6 18.4",
        "kao" to "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0M8 14s1.5 2 4 2 4-2 4-2M9 9h.01M15 9h.01",
        "stk" to "M20 12V7a3 3 0 0 0-3-3H7a3 3 0 0 0-3 3v10a3 3 0 0 0 3 3h5l8-8zM12 20v-4a4 4 0 0 1 4-4h4",
        "mine" to "m12 3 2.8 5.7 6.2.9-4.5 4.4 1.1 6.2-5.6-3-5.6 3 1.1-6.2L3 9.6l6.2-.9L12 3Z"
    )

    /** Путь иконки вкладки для PathParser.createPathFromPathData */
    fun iconPathData(id: String): String = ICON_PATHS[id] ?: ICON_PATHS.getValue("sign")

    /** Наборы, которые идут в самом конце полосы вкладок, после смайлов, стикеров и «Мои» */
    private val SYMBOL_IDS = listOf("hier", "rune", "ornm", "sign")

    /** Все вкладки по порядку: Недавние, смайлы, каомодзи, Стикеры, Мои, Символы */
    val TAB_IDS: List<String> by lazy {
        listOf(ID_RECENT) +
            PACKS.map { it.id }.filter { it !in SYMBOL_IDS } +
            listOf(ID_STICKERS, ID_MINE) +
            SYMBOL_IDS.filter { pack(it) != null }
    }

    fun pack(id: String): EmojiPack? = PACKS.firstOrNull { it.id == id }

    /** true, если вкладка показывается как список текстов (каомодзи) */
    fun isTextTab(id: String): Boolean = pack(id)?.textMode == true

    /** true, если вкладка показывается крупными ячейками стикеров */
    fun isStickerTab(id: String): Boolean = id == ID_STICKERS

    /** Содержимое вкладки: недавние, стикеры и "Мои" берутся из Prefs, остальные из PACKS */
    fun itemsFor(id: String, prefs: Prefs): List<String> = when (id) {
        ID_RECENT -> prefs.recentEmoji
        ID_MINE -> prefs.mineEmoji
        ID_STICKERS -> prefs.stickers
        else -> pack(id)?.items.orEmpty()
    }
}
