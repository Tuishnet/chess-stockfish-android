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

    // Обновления: проверять ли раз в день и что нашли.
    var checkUpdates by mutableStateOf(prefs.getBoolean("checkUpdates", true)); private set
    var update by mutableStateOf<Updates.Release?>(null); private set
    /** Итог ручной проверки для экрана «О программе»; null — не проверяли. */
    var updateCheckResult by mutableStateOf<String?>(null); private set
    val appVersion: String = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"

    // Оформление
    var themeIndex by mutableIntStateOf(prefs.getInt("theme", 0)); private set
    /** В тёмной теме телефона доска становится тёмной. */
    var autoDarkBoard by mutableStateOf(prefs.getBoolean("autoDark", true)); private set

    // Просмотр партии: номер позиции (0 — начальная), null — текущая позиция.
    var viewPly by mutableStateOf<Int?>(null); private set
    // Разбор: выбранный полуход — доска показывает позицию перед ним; review.size — конечная.
    var reviewPly by mutableIntStateOf(0); private set

    // Конец партии без мата (вдвоём): кто сдался, ничья по соглашению, кто предложил ничью.
    var resigned by mutableStateOf(prefs.getString("resigned", null)); private set
    var drawAgreed by mutableStateOf(prefs.getBoolean("drawAgreed", false)); private set
    var drawOffer by mutableStateOf(prefs.getString("drawOffer", null)); private set

    // Статистика: ключ, засчитанный за текущую партию (чтобы не считать дважды).
    private var recorded = prefs.getString("recorded", null)
    var statsVersion by mutableIntStateOf(0); private set

    // Шахматные часы (только вдвоём). 0 — без часов.
    var clockMinutes by mutableIntStateOf(prefs.getInt("clock", 0)); private set
    /** Добавка к часам за каждый ход, секунд. */
    var clockInc by mutableIntStateOf(prefs.getInt("clockInc", 0)); private set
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
                main.post { startupError = tr("Не удалось запустить бэкенд", "Could not start the backend", "Neizdevās palaist aizmugursistēmu") + ": ${e.message}" }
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
            .putInt("clockInc", clockInc).putString("resigned", resigned).putBoolean("drawAgreed", drawAgreed)
            .putString("drawOffer", drawOffer)
        state?.let { e.putString("moves", JSONArray(it.moves).toString()) }
        e.apply()
    }

    /** Нужен ли Stockfish в этой партии. Вдвоём без подсказок и шансов он не запускается. */
    private val needsEngine get() = vsEngine || showHints || showChances

    private val playerColor get() = if (playerIsWhite) "white" else "black"

    /** Партия окончена: мат, ничья, вышло время, сдача или ничья по соглашению. */
    val isOver: Boolean get() = state?.gameOver == true || flagged != null || resigned != null || drawAgreed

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

    // --- Что показывает доска: текущую позицию, просмотр или разбор ---

    /** Номер показанной позиции; null — текущая. */
    val shownPly: Int? get() = if (review != null) reviewPly else viewPly

    /** Можно ли ходить на доске (а не смотреть прошлую позицию). */
    val interactive: Boolean get() = shownPly == null

    val shownBoard: List<String>
        get() {
            val s = state ?: return emptyList()
            val ply = shownPly ?: return s.board
            return s.positions.getOrNull(ply)?.let { GameState.boardFromPlacement(it) } ?: s.board
        }

    val lastMoveSquares: Set<Int>
        get() {
            val s = state ?: return emptySet()
            val ply = shownPly
            // В разборе ход показывается стрелкой, а не подсветкой (кроме конечной позиции).
            val m = when {
                ply == null -> s.lastMove
                review != null && ply < s.moves.size -> null
                else -> s.moves.getOrNull(ply - 1)
            } ?: return emptySet()
            return setOfNotNull(index(m.substring(0, 2)), index(m.substring(2, 4)))
        }

    val checkedKing: Int?
        get() = state?.takeIf { it.inCheck && interactive }?.let { s -> s.board.indexOf((if (s.turn == "white") "w" else "b") + "K") }

    enum class ArrowKind { Hint, Played, Best }
    data class Arrow(val uci: String, val kind: ArrowKind, val mark: String = "")

    /** Стрелки: подсказка в партии; в разборе — сыгранный ход и лучший. */
    val arrows: List<Arrow>
        get() {
            val r = review
            if (r != null) {
                val m = r.getOrNull(reviewPly) ?: return emptyList()
                val played = state?.moves?.getOrNull(reviewPly) ?: return emptyList()
                return listOfNotNull(Arrow(played, ArrowKind.Played, m.mark), m.bestUci?.let { Arrow(it, ArrowKind.Best) })
            }
            if (viewPly != null) return emptyList()
            return listOfNotNull(hintMove?.let { Arrow(it, ArrowKind.Hint) })
        }

    /** Листать партию: [d] = −1 назад, +1 вперёд. В разборе — по ходам разбора. */
    fun viewStep(d: Int) {
        val n = state?.moves?.size ?: return
        if (review != null) {
            reviewPly = (reviewPly + d).coerceIn(0, n)
            return
        }
        val next = ((viewPly ?: n) + d).coerceIn(0, n)
        viewPly = if (next == n) null else next
        selected = null
    }

    fun viewLive() {
        viewPly = null
    }

    fun selectReview(ply: Int) {
        reviewPly = ply.coerceIn(0, state?.moves?.size ?: 0)
    }

    /** Можно ли взять эту фигуру (для перетаскивания). */
    fun canPick(i: Int): Boolean {
        val s = state ?: return false
        val own = if (vsEngine) (if (playerIsWhite) "w" else "b") else movingColor
        return isPlayersTurn && interactive && s.board.getOrNull(i)?.startsWith(own) == true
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
        if (viewPly != null) { viewLive(); return }
        if (!isPlayersTurn || review != null) return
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
        viewPly = null
        val mover = state?.turn
        send(JSONObject().put("cmd", "move").put("uci", uci)) { st ->
            if (st != null && st.error == null) {
                // Ход соперника отклоняет его предложение ничьей.
                if (drawOffer != null && drawOffer != mover) drawOffer = null
                addIncrement(mover, st)
            }
            afterPosition(st)
        }
    }

    /** Добавка к часам сходившего (со второго хода партии, когда часы уже идут). */
    private fun addIncrement(mover: String?, st: GameState) {
        if (vsEngine || clockMinutes == 0 || clockInc == 0 || st.history.size < 2 || isOver) return
        if (mover == "white") { wExact += clockInc * 1000L; whiteMs = wExact }
        else { bExact += clockInc * 1000L; blackMs = bExact }
        save()
    }

    // --- Сдача и ничья по соглашению (вдвоём) ---

    fun resign(white: Boolean) {
        if (isOver) return
        resigned = if (white) "white" else "black"
        drawOffer = null
        selected = null
        finished()
    }

    fun offerDraw(white: Boolean) {
        if (isOver) return
        drawOffer = if (white) "white" else "black"
        save()
    }

    fun answerDraw(accept: Boolean) {
        if (accept && !isOver) {
            drawAgreed = true
            selected = null
        }
        drawOffer = null
        finished()
    }

    /** Партия могла закончиться: сохранить и обновить статистику. */
    private fun finished() {
        save()
        updateStats()
    }

    // --- Итог, запись партии и статистика ---

    /** Итог в нотации PGN: "1-0", "0-1", "1/2-1/2" или "*" (партия идёт). */
    val result: String
        get() {
            val s = state ?: return "*"
            return when {
                flagged != null -> if (flagged == "white") "0-1" else "1-0"
                resigned != null -> if (resigned == "white") "0-1" else "1-0"
                drawAgreed -> "1/2-1/2"
                !s.gameOver -> "*"
                s.outcomeCode == "white_wins" -> "1-0"
                s.outcomeCode == "black_wins" -> "0-1"
                else -> "1/2-1/2"
            }
        }

    /** Партия в формате PGN — его понимают lichess, chess.com и шахматные программы. */
    fun pgn(): String {
        val s = state ?: return ""
        val date = java.text.SimpleDateFormat("yyyy.MM.dd", java.util.Locale.US).format(java.util.Date())
        val engine = "Stockfish 19 (${level.name})"
        val (white, black) = when {
            !vsEngine -> tr("Белые", "White", "Baltie") to tr("Чёрные", "Black", "Melnie")
            playerIsWhite -> tr("Игрок", "Player", "Spēlētājs") to engine
            else -> engine to tr("Игрок", "Player", "Spēlētājs")
        }
        val tags = mutableListOf(
            "Event" to tr("Шахматы со Stockfish", "Chess with Stockfish", "Šahs ar Stockfish"), "Site" to "?", "Date" to date, "Round" to "-",
            "White" to white, "Black" to black, "Result" to result,
        )
        s.opening?.let { tags += "Opening" to it }
        if (!vsEngine && clockMinutes > 0) tags += "TimeControl" to "${clockMinutes * 60}+$clockInc"
        if (flagged != null) tags += "Termination" to "time forfeit"
        val head = tags.joinToString("\n") { (k, v) -> "[$k \"${v.replace("\"", "'")}\"]" }
        val words = s.history.chunked(2).flatMapIndexed { n, m -> listOf("${n + 1}.") + m } + result
        val body = StringBuilder()
        var line = 0
        for (w in words) {
            if (line > 0 && line + 1 + w.length > 80) { body.append('\n'); line = 0 }
            if (line > 0) { body.append(' '); line++ }
            body.append(w); line += w.length
        }
        return "$head\n\n$body\n"
    }

    /** Ключ статистики для итога партии; null — партия не окончена. */
    private fun statKey(): String? {
        val r = result
        if (r == "*") return null
        return if (vsEngine) {
            val win = if (playerIsWhite) "1-0" else "0-1"
            "stat_${level.skill}_" + when (r) { win -> "w"; "1/2-1/2" -> "d"; else -> "l" }
        } else "stat_two_" + when (r) { "1-0" -> "white"; "0-1" -> "black"; else -> "draw" }
    }

    /** Засчитать итог партии один раз; если его отменили (ход назад после мата) — снять. */
    private fun updateStats() {
        val key = statKey()
        if (key == recorded) return
        val e = prefs.edit()
        recorded?.let {
            e.putInt(it, (prefs.getInt(it, 0) - 1).coerceAtLeast(0))
            // Вернуть рейтинг, каким он был до этой партии.
            if (prefs.contains("ratingUndo")) {
                e.putFloat("rating", prefs.getFloat("ratingUndo", StartRating))
                e.putInt("ratedGames", prefs.getInt("ratedGamesUndo", 0))
                e.remove("ratingUndo")
            }
        }
        key?.let {
            e.putInt(it, prefs.getInt(it, 0) + 1)
            if (vsEngine) {
                val r = prefs.getFloat("rating", StartRating)
                val n = prefs.getInt("ratedGames", 0)
                val score = when { it.endsWith("_w") -> 1.0; it.endsWith("_d") -> 0.5; else -> 0.0 }
                e.putFloat("ratingUndo", r).putInt("ratedGamesUndo", n)
                e.putFloat("rating", newRating(r, n, LevelElo.getValue(level.skill), score).toFloat())
                e.putInt("ratedGames", n + 1)
            }
        }
        recorded = key
        e.putString("recorded", key).apply()
        statsVersion++
    }

    fun stat(key: String) = prefs.getInt(key, 0)

    /** Примерный рейтинг по партиям против Stockfish и число этих партий. */
    val rating: Pair<Int, Int>
        get() {
            @Suppress("UNUSED_VARIABLE") val v = statsVersion
            return Math.round(prefs.getFloat("rating", StartRating)) to prefs.getInt("ratedGames", 0)
        }

    fun resetStats() {
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith("stat_") || it.startsWith("rating") || it.startsWith("ratedGames") }
            .forEach { e.remove(it) }
        e.apply()
        statsVersion++
    }

    fun changeCheckUpdates(on: Boolean) {
        checkUpdates = on
        prefs.edit().putBoolean("checkUpdates", on).apply()
        if (!on) update = null
    }

    /** Проверить новую версию: сама — не чаще раза в сутки, вручную ([force]) — сразу. */
    fun checkForUpdate(force: Boolean = false) {
        if (!force && (!checkUpdates || System.currentTimeMillis() - prefs.getLong("updateChecked", 0) < 24 * 3600_000L)) return
        if (force) updateCheckResult = tr("Проверяю…", "Checking…", "Pārbaudu…")
        Thread {
            val r = Updates.latest()
            main.post {
                if (r != null) prefs.edit().putLong("updateChecked", System.currentTimeMillis()).apply()
                val isNew = r != null && Updates.newer(r.version, appVersion)
                if (isNew && (force || prefs.getString("skipVersion", null) != r!!.version)) update = r
                if (force) updateCheckResult = when {
                    r == null -> tr("Не удалось связаться с GitHub", "Could not reach GitHub", "Neizdevās sazināties ar GitHub")
                    isNew -> tr("Вышла версия ${r.version}", "Version ${r.version} is available", "Pieejama versija ${r.version}")
                    else -> tr("У вас последняя версия", "You have the latest version", "Jums ir jaunākā versija")
                }
            }
        }.start()
    }

    /** Скрыть сообщение об этой версии до следующей. */
    fun skipUpdate() {
        update?.let { prefs.edit().putString("skipVersion", it.version).apply() }
        update = null
    }

    fun setAutoDark(on: Boolean) {
        autoDarkBoard = on
        prefs.edit().putBoolean("autoDark", on).apply()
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
        reviewPly = 0
        viewPly = null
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
        hints: Boolean = showHints, chances: Boolean = showChances, inc: Int = clockInc,
    ) {
        if (thinking || backend == null) return
        recorded = null
        prefs.edit().remove("recorded").apply()
        resigned = null
        drawAgreed = false
        drawOffer = null
        viewPly = null
        clockInc = if (engine) 0 else inc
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
                val mateFor = when (s.outcomeCode) {
                    "white_wins" -> true
                    "black_wins" -> false
                    else -> null
                }
                return when (mateFor) {
                    null -> outcomeText(s.outcomeCode)
                    playerIsWhite -> tr("Мат. Вы победили", "Checkmate. You won", "Mats. Jūs uzvarējāt")
                    else -> tr("Мат. Победил Stockfish", "Checkmate. Stockfish won", "Mats. Uzvarēja Stockfish")
                }
            }
            if (thinking || s.turn != playerColor) return tr("Stockfish думает…", "Stockfish is thinking…", "Stockfish domā…")
            return if (s.inCheck) tr("Шах", "Check", "Šahs") else tr("Ваш ход", "Your move", "Jūsu gājiens")
        }

    /** Ничья по правилам — текстом на текущем языке. */
    fun outcomeText(code: String?): String = when (code) {
        "stalemate" -> tr("Пат — ничья", "Stalemate — draw", "Pats — neizšķirts")
        "insufficient" -> tr("Ничья · мало материала", "Draw · insufficient material", "Neizšķirts · nepietiek materiāla")
        "fifty" -> tr("Ничья · правило 50 ходов", "Draw · 50-move rule", "Neizšķirts · 50 gājienu noteikums")
        "repetition" -> tr("Ничья · троекратное повторение", "Draw · threefold repetition", "Neizšķirts · trīskārtēja atkārtošanās")
        else -> ""
    }

    fun undo() {
        val s = state ?: return
        if (thinking || flagged != null || resigned != null || drawAgreed) return
        viewPly = null
        drawOffer = null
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
            finished()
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
                    updateStats()
                }
                then?.invoke(st)
            }, t0 + minMs)
        }
    }

    /** Уровень Stockfish; название — на текущем языке. */
    data class Level(val skill: Int) {
        val name: String get() = when (skill) {
            0 -> tr("Новичок", "Beginner", "Iesācējs")
            5 -> tr("Любитель", "Amateur", "Amatieris")
            10 -> tr("Клубный", "Club", "Klubs")
            15 -> tr("Мастер", "Master", "Meistars")
            else -> tr("Максимум", "Maximum", "Maksimums")
        }
    }

    companion object {
        val Levels = listOf(Level(0), Level(5), Level(10), Level(15), Level(20))

        /**
         * Сила уровней по шкале CCRL Blitz (рейтинги программ, не FIDE и не lichess).
         * Обращена формула UCI_Elo → Skill Level из исходников Stockfish 19 (search.h);
         * уровень 20 — верхний край этой шкалы.
         */
        val LevelElo = mapOf(0 to 1347.0, 5 to 2197.0, 10 to 2786.0, 15 to 3057.0, 20 to 3190.0)
        const val StartRating = 1200f

        /** Рейтинг Эло после партии: первые 20 партий меняют его сильнее (K = 40), дальше K = 20. */
        fun newRating(r: Float, games: Int, opp: Double, score: Double): Double {
            val expected = 1 / (1 + Math.pow(10.0, (opp - r) / 400))
            val k = if (games < 20) 40 else 20
            return r + k * (score - expected)
        }

        fun name(i: Int) = "${"abcdefgh"[i % 8]}${8 - i / 8}"
        fun index(sq: String): Int? {
            if (sq.length != 2) return null
            val f = "abcdefgh".indexOf(sq[0]); val r = sq[1].digitToIntOrNull() ?: return null
            return if (f < 0) null else (8 - r) * 8 + f
        }
    }
}
