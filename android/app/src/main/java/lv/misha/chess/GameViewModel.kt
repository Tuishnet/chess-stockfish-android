package lv.misha.chess

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class GameViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("game", Context.MODE_PRIVATE)

    var state by mutableStateOf<GameState?>(null); private set
    var selected by mutableStateOf<Int?>(null); private set
    var thinking by mutableStateOf(false); private set
    var level by mutableStateOf(Levels.getOrElse(prefs.getInt("level", 2)) { Levels[2] }); private set
    var playerIsWhite by mutableStateOf(prefs.getBoolean("white", true)); private set
    /** true — против Stockfish, false — вдвоём на одном телефоне. */
    var vsEngine by mutableStateOf(prefs.getBoolean("engine", true)); private set
    var pendingPromotion by mutableStateOf<List<String>>(emptyList())
    var startupError by mutableStateOf<String?>(null); private set

    // Подсказка и разбор
    var hintMove by mutableStateOf<String?>(null); private set
    var hintLoading by mutableStateOf(false); private set
    var review by mutableStateOf<List<GameState.Reviewed>?>(null); private set
    var reviewing by mutableStateOf(false); private set

    // Помощь в партии: выбирается при начале партии
    var showHints by mutableStateOf(prefs.getBoolean("hints", true)); private set
    var showChances by mutableStateOf(prefs.getBoolean("chances", true)); private set

    // Оформление
    var themeIndex by mutableIntStateOf(prefs.getInt("theme", 0)); private set

    // Шахматные часы (только вдвоём). 0 — без часов.
    var clockMinutes by mutableIntStateOf(prefs.getInt("clock", 0)); private set
    var whiteMs by mutableLongStateOf(prefs.getLong("whiteMs", 0)); private set
    var blackMs by mutableLongStateOf(prefs.getLong("blackMs", 0)); private set
    /** Чьё время вышло: "white" / "black". */
    var flagged by mutableStateOf(prefs.getString("flagged", null)); private set

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var backend: Backend? = null
    private val nativeDir = app.applicationInfo.nativeLibraryDir

    // --- Жизненный цикл: Stockfish работает, только пока игра на экране ---

    /** Запустить движок и восстановить сохранённую партию. */
    fun resume() {
        if (backend != null) return
        worker.execute {
            try {
                val b = Backend(nativeDir)
                val moves = JSONArray(prefs.getString("moves", "[]"))
                main.post {
                    backend = b
                    startupError = null
                    val skill = if (vsEngine) level.skill else 20
                    send(JSONObject().put("cmd", "load").put("level", skill).put("moves", moves).put("need", needsEngine)) { st ->
                        startClock()
                        afterPosition(st)
                    }
                }
            } catch (e: Exception) {
                main.post { startupError = "Не удалось запустить бэкенд: ${e.message}" }
            }
        }
    }

    /** Игра ушла с экрана: выгружаем Stockfish (освобождает ~370 МБ), часы на паузе. */
    fun pause() {
        stopClock()
        main.removeCallbacks(analyzeLater)
        save()
        backend?.close()
        backend = null
    }

    override fun onCleared() {
        pause()
        worker.shutdownNow()
    }

    private fun save() {
        val e = prefs.edit()
            .putBoolean("engine", vsEngine).putBoolean("white", playerIsWhite)
            .putBoolean("hints", showHints).putBoolean("chances", showChances)
            .putInt("level", Levels.indexOf(level)).putInt("clock", clockMinutes)
            .putLong("whiteMs", wExact).putLong("blackMs", bExact).putString("flagged", flagged)
        state?.let { e.putString("moves", JSONArray(it.moves).toString()) }
        e.apply()
    }

    /** Нужен ли Stockfish в этой партии. Вдвоём без подсказок и шансов он не запускается. */
    private val needsEngine get() = vsEngine || showHints || showChances

    private val playerColor get() = if (playerIsWhite) "white" else "black"

    /** Партия окончена: мат, ничья или вышло время. */
    val isOver: Boolean get() = state?.gameOver == true || flagged != null

    private val isPlayersTurn
        get() = state?.let { !isOver && (!vsEngine || it.turn == playerColor) } == true && !thinking

    /** Цвет фигур того, кто сейчас ходит. */
    val movingColor: String get() = if (state?.turn == "black") "b" else "w"

    // --- Клетки: индекс 0 = a8, 63 = h1. Экранные строка/столбец зависят от цвета игрока ---

    fun index(row: Int, col: Int) = if (playerIsWhite) row * 8 + col else (7 - row) * 8 + (7 - col)
    fun screenRow(i: Int) = if (playerIsWhite) i / 8 else 7 - i / 8
    fun screenCol(i: Int) = if (playerIsWhite) i % 8 else 7 - i % 8

    fun targets(from: Int): Set<Int> {
        val f = name(from)
        return state?.legal.orEmpty().filter { it.startsWith(f) }.mapNotNull { index(it.substring(2, 4)) }.toSet()
    }

    val lastMoveSquares: Set<Int>
        get() = state?.lastMove?.let { setOfNotNull(index(it.substring(0, 2)), index(it.substring(2, 4))) }.orEmpty()

    val checkedKing: Int?
        get() = state?.takeIf { it.inCheck }?.let { s -> s.board.indexOf((if (s.turn == "white") "w" else "b") + "K") }

    /** Можно ли взять эту фигуру (для перетаскивания). */
    fun canPick(i: Int): Boolean {
        val s = state ?: return false
        val own = if (vsEngine) (if (playerIsWhite) "w" else "b") else movingColor
        return isPlayersTurn && s.board.getOrNull(i)?.startsWith(own) == true
    }

    fun select(i: Int) {
        selected = i
    }

    /** Взятые фигуры соперника и перевес в материале для стороны [white]. */
    fun captured(white: Boolean): Pair<List<String>, Int> {
        val board = state?.board ?: return emptyList<String>() to 0
        val opp = if (white) "b" else "w"
        val own = if (white) "w" else "b"
        val start = mapOf('Q' to 1, 'R' to 2, 'B' to 2, 'N' to 2, 'P' to 8)
        val taken = start.flatMap { (r, n) ->
            val left = board.count { it == "$opp$r" }
            List((n - left).coerceAtLeast(0)) { "$opp$r" }
        }
        val value = mapOf('Q' to 9, 'R' to 5, 'B' to 3, 'N' to 3, 'P' to 1)
        fun material(c: String) = board.filter { it.startsWith(c) }.sumOf { value[it[1]] ?: 0 }
        return taken to (material(own) - material(opp))
    }

    // --- Действия ---

    fun tap(i: Int) {
        val s = state ?: return
        if (!isPlayersTurn) return
        val from = selected
        if (from != null && i in targets(from)) {
            val prefix = name(from) + name(i)
            val moves = s.legal.filter { it.startsWith(prefix) }
            selected = null
            if (moves.size > 1) pendingPromotion = moves else moves.firstOrNull()?.let(::play)
            return
        }
        selected = if (canPick(i) && selected != i) i else null
    }

    fun play(uci: String) {
        pendingPromotion = emptyList()
        hintMove = null
        send(JSONObject().put("cmd", "move").put("uci", uci)) { st -> afterPosition(st) }
    }

    /** После хода или отмены: против Stockfish — его ход, иначе — пересчёт шансов. */
    private fun afterPosition(st: GameState?) {
        main.removeCallbacks(analyzeLater)
        if (st == null || st.error != null || isOver) return
        if (vsEngine && st.turn != playerColor) engineMove()
        else if (showChances) {
            // Вдвоём ходят быстро: считаем шансы, только если позиция простояла 0,4 с.
            // Без шансов Stockfish не работает вовсе.
            if (vsEngine) analyze() else main.postDelayed(analyzeLater, 400)
        }
    }

    private val analyzeLater = Runnable { analyze() }

    private fun analyze() {
        if (showChances && !isOver) send(JSONObject().put("cmd", "analyze"))
    }

    /** Шансы игрока, в процентах: (победа, ничья, поражение). */
    fun chances(white: Boolean): Triple<Int, Int, Int>? {
        if (!showChances) return null
        val w = state?.evalWdl ?: return null
        val (win, draw, loss) = if (white) Triple(w[0], w[1], w[2]) else Triple(w[2], w[1], w[0])
        return Triple((win + 5) / 10, (draw + 5) / 10, (loss + 5) / 10)
    }

    private fun engineMove() {
        thinking = true
        // На слабых уровнях Stockfish отвечает мгновенно; ход показываем не раньше
        // чем через 0,4 с, чтобы было видно, что ходит соперник.
        send(JSONObject().put("cmd", "engine"), minMs = 400) { st ->
            thinking = false
            afterPosition(st)
        }
    }

    /** Stockfish в полную силу показывает лучший ход стрелкой. Повторное нажатие прячет её. */
    fun hint() {
        if (hintLoading || !isPlayersTurn || !showHints) return
        if (hintMove != null) { hintMove = null; return }
        hintLoading = true
        send(JSONObject().put("cmd", "hint")) { st ->
            hintLoading = false
            hintMove = st?.hint
        }
    }

    /** Разбор партии: ошибки каждого хода. */
    fun startReview() {
        if (reviewing || state?.history.isNullOrEmpty()) return
        reviewing = true
        review = null
        send(JSONObject().put("cmd", "review")) { st ->
            reviewing = false
            review = st?.review ?: emptyList()
        }
    }

    fun closeReview() {
        review = null
    }

    /** Новая партия. [white] = null — цвет случайно. [engine] = false — вдвоём. [clock] — минут на партию. */
    fun newGame(
        white: Boolean? = playerIsWhite, lvl: Level = level, engine: Boolean = vsEngine, clock: Int = clockMinutes,
        hints: Boolean = showHints, chances: Boolean = showChances,
    ) {
        if (thinking || backend == null) return
        vsEngine = engine
        showHints = hints
        showChances = chances
        // Вдвоём белые всегда внизу.
        playerIsWhite = if (engine) white ?: listOf(true, false).random() else true
        level = lvl
        clockMinutes = if (engine) 0 else clock
        whiteMs = clockMinutes * 60_000L
        blackMs = whiteMs
        wExact = whiteMs
        bExact = blackMs
        flagged = null
        selected = null
        hintMove = null
        review = null
        pendingPromotion = emptyList()
        // Вдвоём Stockfish только оценивает позицию — в полную силу.
        val skill = if (engine) lvl.skill else 20
        send(JSONObject().put("cmd", "new").put("level", skill).put("need", needsEngine)) { st -> afterPosition(st) }
    }

    fun setTheme(i: Int) {
        themeIndex = i
        prefs.edit().putInt("theme", i).apply()
    }

    /** Короткий статус от лица игрока (против Stockfish). */
    val statusText: String
        get() {
            val s = state ?: return ""
            if (s.gameOver) {
                val mateFor = when {
                    s.status.contains("Победили белые") -> true
                    s.status.contains("Победили чёрные") -> false
                    else -> null
                }
                return when (mateFor) {
                    null -> s.status.removePrefix("Ничья: ").let { if (it == s.status) it else "Ничья · $it" }
                    playerIsWhite -> "Мат. Вы победили"
                    else -> "Мат. Победил Stockfish"
                }
            }
            if (thinking || s.turn != playerColor) return "Stockfish думает…"
            return if (s.inCheck) "Шах" else "Ваш ход"
        }

    fun undo() {
        val s = state ?: return
        if (thinking || flagged != null) return
        selected = null
        hintMove = null
        // Вдвоём отменяем один ход; против Stockfish — свой ход и его ответ.
        val count = minOf(if (!vsEngine) 1 else if (s.turn == playerColor) 2 else 1, s.history.size)
        send(JSONObject().put("cmd", "undo").put("count", count)) { st -> afterPosition(st) }
    }

    // --- Часы ---

    private var clockRunning = false
    private var lastTick = 0L
    // Точное время; на экран (whiteMs/blackMs) уходит, только когда меняются видимые цифры.
    private var wExact = whiteMs
    private var bExact = blackMs

    /** Часы идут: партия вдвоём с часами, первый ход сделан, партия не окончена. */
    val clockActive: Boolean
        get() = !vsEngine && clockMinutes > 0 && !isOver && !state?.history.isNullOrEmpty()

    /** Шаг, с которым меняются цифры: десятые доли в последние 10 секунд, иначе секунды. */
    private fun shown(ms: Long) = if (ms < 10_000) ms / 100 else 1000 + (ms + 999) / 1000
    private val tick = object : Runnable {
        override fun run() {
            tickClock()
            // Пока до конца больше 11 секунд, хватает 4 проверок в секунду.
            val left = if (state?.turn == "white") wExact else bExact
            main.postDelayed(this, if (clockActive && left < 11_000) 100 else 250)
        }
    }

    private fun startClock() {
        if (clockRunning) return
        clockRunning = true
        lastTick = SystemClock.elapsedRealtime()
        main.post(tick)
    }

    private fun stopClock() {
        if (!clockRunning) return
        tickClock()
        clockRunning = false
        main.removeCallbacks(tick)
    }

    private fun tickClock() {
        val now = SystemClock.elapsedRealtime()
        val dt = now - lastTick
        lastTick = now
        val s = state ?: return
        // Время идёт с первого хода белых.
        if (vsEngine || clockMinutes == 0 || isOver || s.history.isEmpty()) return
        if (s.turn == "white") wExact = (wExact - dt).coerceAtLeast(0) else bExact = (bExact - dt).coerceAtLeast(0)
        if (shown(wExact) != shown(whiteMs)) whiteMs = wExact
        if (shown(bExact) != shown(blackMs)) blackMs = bExact
        if (wExact == 0L || bExact == 0L) {
            whiteMs = wExact
            blackMs = bExact
            flagged = if (whiteMs == 0L) "white" else "black"
            selected = null
            save()
        }
    }

    // --- Связь с бэкендом ---

    private fun send(cmd: JSONObject, minMs: Long = 0, then: ((GameState?) -> Unit)? = null) {
        val b = backend ?: return
        val t0 = SystemClock.uptimeMillis()
        worker.execute {
            val st = try { b.send(cmd) } catch (e: Exception) { null }
            main.postAtTime({
                if (st != null && b === backend) {
                    state = st
                    save()
                }
                then?.invoke(st)
            }, t0 + minMs)
        }
    }

    data class Level(val name: String, val skill: Int)

    companion object {
        val Levels = listOf(
            Level("Новичок", 0), Level("Любитель", 5), Level("Клубный", 10),
            Level("Мастер", 15), Level("Максимум", 20),
        )

        fun name(i: Int) = "${"abcdefgh"[i % 8]}${8 - i / 8}"
        fun index(sq: String): Int? {
            if (sq.length != 2) return null
            val f = "abcdefgh".indexOf(sq[0]); val r = sq[1].digitToIntOrNull() ?: return null
            return if (f < 0) null else (8 - r) * 8 + f
        }
    }
}
