package lv.misha.chess

import org.json.JSONArray
import org.json.JSONObject

/** Состояние партии, которое присылает Rust-бэкенд (тот же, что и в версии для Mac). */
data class GameState(
    val board: List<String>,
    val turn: String,
    val legal: List<String>,
    val lastMove: String?,
    val history: List<String>,
    val status: String,
    val gameOver: Boolean,
    val inCheck: Boolean,
    val evalCp: Int?,
    val evalMate: Int?,
    /** Шансы в промилле: победа белых, ничья, победа чёрных. */
    val evalWdl: List<Int>?,
    val error: String?,
    val engine: String,
    /** Подсказка: лучший ход в UCI. */
    val hint: String?,
    /** Разбор партии. */
    val review: List<Reviewed>?,
    /** Все ходы партии в UCI. */
    val moves: List<String>,
    /** Расстановка (поле FEN) после каждого полухода, начиная с исходной. */
    val positions: List<String>,
    /** Название дебюта на трёх языках: ru, en, lv. */
    val openingNames: List<String>?,
    /** Итог: white_wins, black_wins, stalemate, insufficient, fifty, repetition; null — партия идёт. */
    val outcomeCode: String?,
) {
    /** Название дебюта на текущем языке. */
    val opening: String? get() = openingNames?.let { tr(it[0], it[1], it[2]) }

    data class Reviewed(
        val ply: Int, val san: String, val loss: Int, val mark: String, val best: String?, val bestUci: String?,
    )

    companion object {
        /** 64 клетки от a8 до h1 из расстановки FEN: "" — пусто, иначе "wK", "bP" и т. п. */
        fun boardFromPlacement(placement: String): List<String> {
            val out = ArrayList<String>(64)
            for (c in placement) when {
                c == '/' -> {}
                c.isDigit() -> repeat(c.digitToInt()) { out.add("") }
                else -> out.add((if (c.isUpperCase()) "w" else "b") + c.uppercaseChar())
            }
            return out
        }

        private fun JSONArray.strings() = List(length()) { getString(it) }
        private fun JSONObject.optIntOrNull(k: String) = if (isNull(k)) null else getInt(k)
        private fun JSONObject.optStringOrNull(k: String) = if (isNull(k)) null else getString(k)

        fun parse(line: String): GameState {
            val j = JSONObject(line)
            return GameState(
                board = j.getJSONArray("board").strings(),
                turn = j.getString("turn"),
                legal = j.getJSONArray("legal").strings(),
                lastMove = j.optStringOrNull("last_move"),
                history = j.getJSONArray("history").strings(),
                status = j.getString("status"),
                gameOver = j.getBoolean("game_over"),
                inCheck = j.getBoolean("in_check"),
                evalCp = j.optIntOrNull("eval_cp"),
                evalMate = j.optIntOrNull("eval_mate"),
                evalWdl = if (j.isNull("eval_wdl")) null else j.getJSONArray("eval_wdl").let { a -> List(3) { a.getInt(it) } },
                error = j.optStringOrNull("error"),
                engine = j.getString("engine"),
                hint = j.optStringOrNull("hint"),
                review = if (j.isNull("review")) null else j.getJSONArray("review").let { a ->
                    List(a.length()) {
                        val r = a.getJSONObject(it)
                        Reviewed(r.getInt("ply"), r.getString("san"), r.getInt("loss"), r.getString("mark"),
                            r.optStringOrNull("best"), r.optStringOrNull("best_uci"))
                    }
                },
                moves = j.getJSONArray("moves").strings(),
                positions = j.getJSONArray("positions").strings(),
                openingNames = if (j.isNull("opening_names")) null else j.getJSONArray("opening_names").strings(),
                outcomeCode = j.optStringOrNull("outcome_code"),
            )
        }
    }
}

/**
 * Запускает chess-backend и Stockfish. Оба лежат в APK как lib*.so: Android разрешает
 * запускать программы только из папки нативных библиотек приложения.
 * Вызывать send() только с фонового потока.
 */
class Backend(nativeLibDir: String) {
    private val process = ProcessBuilder("$nativeLibDir/libchessbackend.so").apply {
        environment()["STOCKFISH_PATH"] = "$nativeLibDir/libstockfish.so"
        // Tensor G4: 1 + 3 быстрых ядра, остальные энергоэффективные.
        environment()["STOCKFISH_THREADS"] = "4"
        environment()["STOCKFISH_HASH"] = "32"
    }.start()
    private val writer = process.outputStream.bufferedWriter()
    private val reader = process.inputStream.bufferedReader()

    @Synchronized
    fun send(cmd: JSONObject): GameState? {
        writer.write(cmd.toString())
        writer.newLine()
        writer.flush()
        val line = reader.readLine() ?: return null
        return GameState.parse(line)
    }

    fun close() = process.destroy()
}
