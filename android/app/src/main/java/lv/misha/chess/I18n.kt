package lv.misha.chess

import android.content.res.Configuration

/**
 * Язык интерфейса: русский, латышский или английский. Берётся из языка приложения
 * (в Android 13+ его можно выбрать отдельно от системы), остальные языки — английский.
 */
object I18n {
    @Volatile var lang: String = "ru"; private set

    fun update(config: Configuration) {
        lang = when (config.locales[0]?.language) {
            "ru", "be", "uk" -> "ru"
            "lv" -> "lv"
            else -> "en"
        }
    }
}

/** Текст на текущем языке. */
fun tr(ru: String, en: String, lv: String): String = when (I18n.lang) {
    "en" -> en
    "lv" -> lv
    else -> ru
}

/**
 * Число со словом в нужной форме.
 * ru: 1 партия / 2 партии / 5 партий; en: 1 game / 2 games;
 * lv: 1 partija / 2 partijas / 0, 10–20 partiju.
 */
fun plural(n: Int, ru: Triple<String, String, String>, en: Pair<String, String>, lv: Triple<String, String, String>): String {
    val word = when (I18n.lang) {
        "en" -> if (n == 1) en.first else en.second
        "lv" -> when {
            n % 10 == 0 || n % 100 in 11..19 -> lv.third
            n % 10 == 1 -> lv.first
            else -> lv.second
        }
        else -> when {
            n % 10 == 1 && n % 100 != 11 -> ru.first
            n % 10 in 2..4 && n % 100 !in 12..14 -> ru.second
            else -> ru.third
        }
    }
    return "$n $word"
}
