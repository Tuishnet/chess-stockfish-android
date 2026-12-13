package lv.misha.chess

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Проверка новой версии на GitHub: единственное место, где игра выходит в интернет.
 * Отправляется один GET-запрос к API GitHub, без каких-либо данных об игроке.
 */
object Updates {
    const val REPO = "Tuishnet/chess-stockfish-android"

    data class Release(val version: String, val url: String)

    /** Последний релиз на GitHub или null, если не удалось узнать. Вызывать не в главном потоке. */
    fun latest(): Release? = runCatching {
        val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "chess-android")
        try {
            if (c.responseCode != 200) return null
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            Release(j.getString("tag_name").removePrefix("v"), j.getString("html_url"))
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /** Версия [a] новее [b]: сравнение по числам, "1.10" новее "1.9". */
    fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}
