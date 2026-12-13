package lv.misha.chess

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private val vm: GameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        I18n.update(resources.configuration)
        enableEdgeToEdge()
        setContent {
            val palette = if (isSystemInDarkTheme()) DarkPalette else LightPalette
            CompositionLocalProvider(LocalPalette provides palette) {
                Box(Modifier.fillMaxSize().background(palette.background)) { ChessScreen(vm) }
            }
        }
    }

    // Stockfish держим в памяти, только пока игра на экране.
    override fun onStart() {
        super.onStart()
        vm.resume()
        vm.checkForUpdate()
    }

    override fun onStop() {
        vm.pause()
        super.onStop()
    }
}

// --- Палитра в духе Apple: нейтральные тона, один акцентный цвет ---

data class Palette(
    val background: Color, val surface: Color, val text: Color, val secondary: Color,
    val accent: Color, val fill: Color, val separator: Color,
)

val LightPalette = Palette(
    background = Color(0xFFF5F5F7), surface = Color.White, text = Color(0xFF1D1D1F),
    secondary = Color(0xFF86868B), accent = Color(0xFF007AFF), fill = Color(0x14000000),
    separator = Color(0x1F000000),
)
val DarkPalette = Palette(
    background = Color.Black, surface = Color(0xFF1C1C1E), text = Color(0xFFF5F5F7),
    secondary = Color(0xFF8E8E93), accent = Color(0xFF0A84FF), fill = Color(0x1FFFFFFF),
    separator = Color(0x29FFFFFF),
)
val LocalPalette = staticCompositionLocalOf { LightPalette }

data class BoardTheme(val name: String, val light: Color, val dark: Color)

val BoardThemes get() = listOf(
    BoardTheme(tr("Классика", "Classic", "Klasika"), Color(0xFFEDEBE4), Color(0xFFB3A898)),
    BoardTheme(tr("Дерево", "Wood", "Koks"), Color(0xFFEBD3AE), Color(0xFFA9774B)),
    BoardTheme(tr("Мрамор", "Marble", "Marmors"), Color(0xFFE9E9EB), Color(0xFF9FA3AA)),
    BoardTheme(tr("Зелёная", "Green", "Zaļā"), Color(0xFFEBEED3), Color(0xFF739552)),
    BoardTheme(tr("Синяя", "Blue", "Zilā"), Color(0xFFDFE6EC), Color(0xFF7F99AD)),
)

/** Тёмная доска для тёмной темы телефона: на OLED-экране тёмные клетки почти не тратят энергию. */
val NightBoard get() = BoardTheme(tr("Ночь", "Night", "Nakts"), Color(0xFFAEB3BB), Color(0xFF7C828C))

private val MarkColors = mapOf("??" to Color(0xFFFF3B30), "?" to Color(0xFFFF9500), "?!" to Color(0xFFE0B000))

private fun Modifier.noRippleClick(onClick: () -> Unit) = composed {
    clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
}

@Composable
fun ChessScreen(vm: GameViewModel) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var showNewGame by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }

    vm.startupError?.let {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) { Text(it, color = p.text) }
        return
    }
    val s = vm.state

    val view = LocalView.current
    // Экран не гаснет, только пока идут шахматные часы; иначе гаснет как обычно.
    val keepOn = vm.clockActive
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    // Поделиться партией: запись PGN — в Telegram, почту, на lichess.
    val share = {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, tr("Шахматная партия", "Chess game", "Šaha partija"))
            .putExtra(Intent.EXTRA_TEXT, vm.pgn())
        ctx.startActivity(Intent.createChooser(send, tr("Поделиться партией", "Share game", "Dalīties ar partiju")))
    }

    when {
        vm.reviewing || vm.review != null -> ReviewScreen(vm, share)
        !vm.vsEngine -> TwoPlayerScreen(vm, onNewGame = { showNewGame = true }, onShare = share)
        isWide() -> Row(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                Board(vm, modifier = Modifier.weight(1f, fill = false))
            }
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                EngineHeader(vm)
                Spacer(Modifier.height(8.dp))
                CapturedRow(vm.captured(!vm.playerIsWhite), Modifier.fillMaxWidth())
                CapturedRow(vm.captured(vm.playerIsWhite), Modifier.fillMaxWidth())
                Spacer(Modifier.weight(1f))
                EngineInfo(vm, share)
                Spacer(Modifier.weight(1f))
                EngineButtons(vm) { showNewGame = true }
            }
        }
        else -> Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(20.dp))
            EngineHeader(vm)
            Spacer(Modifier.weight(0.6f))
            CapturedRow(vm.captured(!vm.playerIsWhite), Modifier.fillMaxWidth().widthIn(max = MaxBoard))
            Spacer(Modifier.height(6.dp))
            Board(vm, modifier = Modifier.widthIn(max = MaxBoard).fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            CapturedRow(vm.captured(vm.playerIsWhite), Modifier.fillMaxWidth().widthIn(max = MaxBoard))
            Spacer(Modifier.height(14.dp))
            EngineInfo(vm, share)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(12.dp))
            EngineButtons(vm) { showNewGame = true }
        }
    }

    vm.update?.let { UpdateBanner(it, vm) }

    if (showNewGame) NewGameSheet(vm, onDismiss = { showNewGame = false },
        onStats = { showNewGame = false; showStats = true }, onAbout = { showNewGame = false; showAbout = true })
    if (showStats) StatsSheet(vm) { showStats = false }
    if (showAbout) AboutSheet(vm) { showAbout = false }
    if (vm.pendingPromotion.isNotEmpty()) PromotionOverlay(vm, rotated = !vm.vsEngine && vm.movingColor == "b")
}

/** Сообщение о новой версии сверху экрана. */
@Composable
fun UpdateBanner(r: Updates.Release, vm: GameViewModel) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.widthIn(max = MaxBoard).fillMaxWidth().shadow(12.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp)).background(p.surface).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Вышла версия ${r.version}", "Version ${r.version} is out", "Iznākusi versija ${r.version}"),
                color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(tr("Скачать", "Download", "Lejupielādēt"), color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(r.url)))
                    vm.skipUpdate()
                }.padding(10.dp))
            Text("✕", color = p.secondary, fontSize = 17.sp,
                modifier = Modifier.clip(CircleShape).clickable { vm.skipUpdate() }.padding(10.dp))
        }
    }
}

/** Наибольший размер доски на планшете, чтобы она не растягивалась на весь экран. */
val MaxBoard = 640.dp

/** Экран шире, чем выше: телефон лёжа или планшет в альбомной ориентации. */
@Composable
fun isWide(): Boolean {
    val c = androidx.compose.ui.platform.LocalConfiguration.current
    return c.screenWidthDp > c.screenHeightDp
}

/** Заголовок: соперник, уровень и шансы. */
@Composable
fun EngineHeader(vm: GameViewModel) {
    val p = LocalPalette.current
    val s = vm.state
    Row(Modifier.fillMaxWidth().widthIn(max = MaxBoard), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text("Stockfish", color = p.text, fontSize = 28.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            Text(vm.level.name, color = p.secondary, fontSize = 15.sp)
        }
        (vm.chances(vm.playerIsWhite)?.takeIf { !vm.isOver }?.let { tr("Шансы", "Chances", "Iespējas") + " ${it.first}%" }
            ?: evalText(s)?.takeIf { vm.showChances })?.let {
            Text(it, color = p.secondary, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(p.fill)
                    .padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}

/** Статус, дебют, ходы и «Поделиться». */
@Composable
fun EngineInfo(vm: GameViewModel, share: () -> Unit) {
    val p = LocalPalette.current
    val s = vm.state
    val viewing = vm.viewPly != null
    Column(Modifier.widthIn(max = MaxBoard), horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedContent(if (viewing) tr("Просмотр партии", "Viewing the game", "Partijas apskate") else vm.statusText,
            transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "status") {
            Text(it, Modifier.testTag("status"), color = p.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        s?.error?.let { Text(it, color = Color(0xFFFF3B30), fontSize = 13.sp) }
        Text(if (viewing) tr("Нажмите на доску, чтобы вернуться к игре", "Tap the board to return to the game", "Pieskarieties dēlim, lai atgrieztos spēlē") else s?.opening ?: " ",
            color = p.secondary, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 1,
            modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(4.dp))
        MovesNav(vm)
        if (vm.isOver && !s?.history.isNullOrEmpty()) {
            Text(tr("Поделиться партией", "Share game", "Dalīties ar partiju"), color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { share() }.padding(8.dp))
        }
    }
}

/** Кнопки внизу: «Отменить», «Подсказка»/«Разбор», «Новая партия». */
@Composable
fun EngineButtons(vm: GameViewModel, onNewGame: () -> Unit) {
    val s = vm.state
    Row(Modifier.fillMaxWidth().widthIn(max = MaxBoard).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill(tr("Отменить", "Undo", "Atsaukt"), Modifier.weight(1f), filled = false,
            enabled = !vm.thinking && !s?.history.isNullOrEmpty()) { vm.undo() }
        if (vm.showHints || vm.isOver) HintPill(vm, Modifier.weight(1f).testTag("hint"), enabled = !vm.thinking)
        Pill(tr("Новая партия", "New game", "Jauna partija"), Modifier.weight(1.2f), filled = true) { onNewGame() }
    }
}

/** Ходы партии со стрелками: листать назад и вперёд, не отменяя ходы. */
@Composable
fun MovesNav(vm: GameViewModel) {
    val history = vm.state?.history.orEmpty()
    val n = history.size
    val shown = vm.viewPly ?: n
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        NavButton("‹", enabled = shown > 0) { vm.viewStep(-1) }
        Box(Modifier.weight(1f)) { MovesLine(history, highlight = if (vm.viewPly != null) shown - 1 else -1) }
        NavButton("›", enabled = vm.viewPly != null) { vm.viewStep(1) }
    }
}

@Composable
fun NavButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(text, color = if (enabled) p.accent else p.secondary.copy(alpha = 0.35f), fontSize = 30.sp,
            fontWeight = FontWeight.Medium)
    }
}

/** «Подсказка» во время партии, «Разбор» после неё. */
@Composable
fun HintPill(vm: GameViewModel, modifier: Modifier, enabled: Boolean, fontSize: androidx.compose.ui.unit.TextUnit = 15.sp) {
    when {
        vm.isOver -> Pill(tr("Разбор", "Review", "Analīze"), modifier, filled = false, fontSize = fontSize,
            enabled = !vm.state?.history.isNullOrEmpty()) { vm.startReview() }
        else -> Pill(when {
            vm.hintLoading -> tr("Думаю…", "Thinking…", "Domāju…")
            vm.hintMove != null -> tr("Скрыть", "Hide", "Paslēpt")
            else -> tr("Подсказка", "Hint", "Padoms")
        }, modifier, filled = false, fontSize = fontSize, enabled = enabled && !vm.hintLoading) { vm.hint() }
    }
}

/**
 * Вдвоём: телефон лежит на столе между игроками. Чёрные сидят сверху — их панель
 * и фигуры развёрнуты к ним.
 */
@Composable
fun TwoPlayerScreen(vm: GameViewModel, onNewGame: () -> Unit, onShare: () -> Unit) {
    if (isWide()) {
        // Лёжа: доска в середине, панели игроков по бокам, панель чёрных развёрнута.
        Row(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerPanel(vm, white = false, onNewGame, onShare, Modifier.weight(1f).rotate(180f), compact = true)
            Spacer(Modifier.width(12.dp))
            Board(vm, rotateBlack = true, modifier = Modifier.fillMaxHeight())
            Spacer(Modifier.width(12.dp))
            PlayerPanel(vm, white = true, onNewGame, onShare, Modifier.weight(1f), compact = true)
        }
        return
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PlayerPanel(vm, white = false, onNewGame, onShare, Modifier.weight(1f).fillMaxWidth().widthIn(max = MaxBoard).rotate(180f))
        Board(vm, rotateBlack = true, modifier = Modifier.widthIn(max = MaxBoard).fillMaxWidth())
        PlayerPanel(vm, white = true, onNewGame, onShare, Modifier.weight(1f).fillMaxWidth().widthIn(max = MaxBoard))
    }
}

@Composable
fun PlayerPanel(
    vm: GameViewModel, white: Boolean, onNewGame: () -> Unit, onShare: () -> Unit, modifier: Modifier,
    compact: Boolean = false,
) {
    val p = LocalPalette.current
    val s = vm.state
    val me = if (white) "white" else "black"
    val opp = if (white) "black" else "white"
    val myTurn = s != null && !vm.isOver && s.turn == me
    val over = vm.isOver
    val status = when {
        s == null -> ""
        vm.flagged != null -> if (vm.flagged == me) tr("Время вышло", "Time is up", "Laiks beidzies") else tr("Победа!", "Victory!", "Uzvara!")
        vm.resigned != null -> if (vm.resigned == me) tr("Вы сдались", "You resigned", "Jūs padevāties") else tr("Победа!", "Victory!", "Uzvara!")
        vm.drawAgreed -> tr("Ничья по соглашению", "Draw by agreement", "Neizšķirts pēc vienošanās")
        s.outcomeCode == "white_wins" || s.outcomeCode == "black_wins" ->
            if ((s.outcomeCode == "white_wins") == white) tr("Победа!", "Victory!", "Uzvara!") else tr("Мат", "Checkmate", "Mats")
        s.gameOver -> vm.outcomeText(s.outcomeCode)
        vm.drawOffer == opp -> tr("Соперник предлагает ничью", "Opponent offers a draw", "Pretinieks piedāvā neizšķirtu")
        myTurn && s.inCheck -> tr("Шах · ваш ход", "Check · your move", "Šahs · jūsu gājiens")
        myTurn -> tr("Ваш ход", "Your move", "Jūsu gājiens")
        else -> tr("Ход соперника", "Opponent's move", "Pretinieka gājiens")
    }
    // «Сдаться» срабатывает со второго нажатия, чтобы не сдаться случайно.
    var confirmResign by remember { mutableStateOf(false) }
    LaunchedEffect(confirmResign) {
        if (confirmResign) { kotlinx.coroutines.delay(3000); confirmResign = false }
    }
    Column(modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                AnimatedContent(status, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "st") {
                    Text(it, Modifier.testTag("status_$me"), color = if (myTurn || over || vm.drawOffer == opp) p.text else p.secondary,
                        fontSize = if (over && it.length > 12) 22.sp else if (myTurn || over) 26.sp else 20.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (white) tr("Белые", "White", "Baltie") else tr("Чёрные", "Black", "Melnie"), color = p.secondary, fontSize = 15.sp)
                    Spacer(Modifier.width(8.dp))
                    CapturedRow(vm.captured(white))
                }
                s?.opening?.let { Text(it, Modifier.testTag("opening_$me"), color = p.secondary, fontSize = 13.sp, maxLines = 1) }
            }
            Chances(vm.chances(white).takeIf { !over })
        }
        if (vm.clockMinutes > 0) {
            Spacer(Modifier.height(8.dp))
            Clock(if (white) vm.whiteMs else vm.blackMs, active = myTurn && !s?.history.isNullOrEmpty())
        }
        Spacer(Modifier.height(12.dp))
        val small = 14.sp
        val noMoves = s?.history.isNullOrEmpty()
        // Кнопки: (вес, кнопка). В узкой панели (телефон лёжа) — по две в ряд.
        val buttons: List<Pair<Float, @Composable (Modifier) -> Unit>> = when {
            over -> listOf(
                1f to { m -> Pill(tr("Разбор", "Review", "Analīze"), m.testTag("review_$me"), filled = false, enabled = !noMoves) { vm.startReview() } },
                1f to { m -> Pill(tr("Поделиться", "Share", "Dalīties"), m, filled = false, enabled = !noMoves) { onShare() } },
                1.2f to { m -> Pill(tr("Новая партия", "New game", "Jauna partija"), m, filled = true) { onNewGame() } },
            )
            vm.drawOffer == opp -> listOf(
                1f to { m -> Pill(tr("Принять ничью", "Accept draw", "Pieņemt neizšķirtu"), m, filled = true) { vm.answerDraw(true) } },
                1f to { m -> Pill(tr("Отклонить", "Decline", "Noraidīt"), m, filled = false) { vm.answerDraw(false) } },
            )
            else -> listOfNotNull(
                1f to { m -> Pill(tr("Отменить", "Undo", "Atsaukt"), m, filled = false, fontSize = small, enabled = !noMoves) { vm.undo() } },
                if (vm.showHints) 1.1f to { m -> HintPill(vm, m, enabled = myTurn, fontSize = small) } else null,
                0.9f to { m ->
                    Pill(if (vm.drawOffer == me) tr("Предложено", "Offered", "Piedāvāts") else tr("Ничья", "Draw", "Neizšķirts"), m,
                        filled = false, fontSize = small, enabled = vm.drawOffer == null && !noMoves) { vm.offerDraw(white) }
                },
                0.9f to { m ->
                    Pill(if (confirmResign) tr("Точно?", "Sure?", "Tiešām?") else tr("Сдаться", "Resign", "Padoties"), m.testTag("resign_$me"),
                        filled = confirmResign, fontSize = small, enabled = !noMoves) {
                        if (confirmResign) vm.resign(white) else confirmResign = true
                    }
                },
            )
        }
        for ((n, row) in (if (compact) buttons.chunked(2) else listOf(buttons)).withIndex()) {
            if (n > 0) Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((w, button) in row) button(Modifier.weight(if (compact) 1f else w))
            }
        }
    }
}

/** Шахматные часы одного игрока. */
@Composable
fun Clock(ms: Long, active: Boolean) {
    val p = LocalPalette.current
    val total = (ms + 999) / 1000
    val text = if (ms < 10_000) "0:%02d.%d".format(ms / 1000, (ms % 1000) / 100)
    else "%d:%02d".format(total / 60, total % 60)
    val color = when {
        active && ms < 30_000 -> Color(0xFFFF3B30)
        active -> p.text
        else -> p.secondary
    }
    Text(text, color = color, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (active) p.fill else Color.Transparent)
            .padding(horizontal = 12.dp, vertical = 2.dp))
}

/** Взятые фигуры соперника и перевес в материале. */
@Composable
fun CapturedRow(c: Pair<List<String>, Int>, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(modifier.height(22.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
        for (piece in c.first) Image(painterResource(pieceRes(piece)), null, Modifier.size(20.dp))
        if (c.second > 0) Text("+${c.second}", color = p.secondary, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Шансы игрока по оценке Stockfish: проценты и тонкая полоска победа/ничья/поражение. */
@Composable
fun Chances(c: Triple<Int, Int, Int>?) {
    val p = LocalPalette.current
    Column(Modifier.width(130.dp), horizontalAlignment = Alignment.End) {
        if (c == null) return@Column
        Text("${c.first}%", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(tr("шанс победы", "chance to win", "uzvaras iespēja"), color = p.secondary, fontSize = 13.sp)
        Text(tr("ничья", "draw", "neizšķirts") + " ${c.second}%", color = p.secondary, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape)) {
            if (c.first > 0) Box(Modifier.weight(c.first.toFloat()).fillMaxHeight().background(p.accent))
            if (c.second > 0) Box(Modifier.weight(c.second.toFloat()).fillMaxHeight().background(p.separator))
            if (c.third > 0) Box(Modifier.weight(c.third.toFloat()).fillMaxHeight().background(p.fill))
        }
    }
}

@Composable
fun Pill(
    text: String, modifier: Modifier = Modifier, filled: Boolean, enabled: Boolean = true,
    fontSize: androidx.compose.ui.unit.TextUnit = 15.sp, onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        modifier.height(50.dp).clip(RoundedCornerShape(14.dp))
            .background(if (filled) p.accent else p.fill)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val color = when {
            filled -> Color.White
            enabled -> p.accent
            else -> p.secondary.copy(alpha = 0.5f)
        }
        Text(text, color = color, fontSize = fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun MovesLine(history: List<String>, highlight: Int = -1) {
    val p = LocalPalette.current
    val scroll = rememberScrollState()
    LaunchedEffect(history.size, highlight) {
        val k = if (highlight >= 0) (highlight + 1f) / history.size.coerceAtLeast(1) else 1f
        scroll.animateScrollTo((scroll.maxValue * k).toInt())
    }
    val text = buildAnnotatedString {
        history.forEachIndexed { i, m ->
            if (i % 2 == 0) append(if (i == 0) "${i / 2 + 1}. " else "   ${i / 2 + 1}. ") else append(" ")
            if (i == highlight) withStyle(SpanStyle(color = p.text, fontWeight = FontWeight.Bold)) { append(m) }
            else append(m)
        }
        if (history.isEmpty()) append(" ")
    }
    Box(Modifier.fillMaxWidth().horizontalScroll(scroll), contentAlignment = Alignment.Center) {
        Text(text, color = p.secondary, fontSize = 15.sp, maxLines = 1, softWrap = false)
    }
}

/**
 * Доска: клетки, стрелка подсказки и фигуры отдельными слоями, чтобы фигура
 * могла плавно ехать по доске и тянуться за пальцем.
 */
@Composable
fun Board(vm: GameViewModel, rotateBlack: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth()) {
    val p = LocalPalette.current
    val s = vm.state
    val board = vm.shownBoard
    val theme = if (isSystemInDarkTheme() && vm.autoDarkBoard) NightBoard
        else BoardThemes.getOrElse(vm.themeIndex) { BoardThemes[0] }
    val haptic = LocalHapticFeedback.current
    val targets = if (vm.interactive) vm.selected?.let { vm.targets(it) }.orEmpty() else emptySet()
    val last = vm.lastMoveSquares
    val check = vm.checkedKing
    val shape = RoundedCornerShape(14.dp)

    // Перетаскивание
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var dropped by remember { mutableStateOf<String?>(null) }

    // Анимация последнего хода: фигура едет с исходной клетки
    val progress = remember { Animatable(1f) }
    var animMove by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var prevMoves by remember { mutableStateOf(s?.moves.orEmpty()) }
    LaunchedEffect(s?.moves) {
        val moves = s?.moves.orEmpty()
        val isNew = moves.size == prevMoves.size + 1 && moves.dropLast(1) == prevMoves
        prevMoves = moves
        animMove = null
        progress.snapTo(1f)
        val lm = moves.lastOrNull()
        val wasDropped = dropped?.let { lm?.startsWith(it) } == true
        dropped = null
        if (isNew && lm != null && !wasDropped) {
            val f = GameViewModel.index(lm.substring(0, 2))
            val t = GameViewModel.index(lm.substring(2, 4))
            if (f != null && t != null) {
                animMove = f to t
                progress.snapTo(0f)
                progress.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
                animMove = null
            }
        }
    }

    BoxWithConstraints(
        modifier.aspectRatio(1f).testTag("board")
            .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
            .clip(shape)
    ) {
        val sqPx = constraints.maxWidth / 8f
        val sqDp = maxWidth / 8
        fun squareAt(o: Offset) = vm.index((o.y / sqPx).toInt().coerceIn(0, 7), (o.x / sqPx).toInt().coerceIn(0, 7))

        // Слой 1: клетки, подсветка, шах, возможные ходы
        Column(Modifier.fillMaxSize()) {
            for (row in 0 until 8) {
                Row(Modifier.weight(1f)) {
                    for (col in 0 until 8) {
                        val i = vm.index(row, col)
                        val piece = board.getOrNull(i).orEmpty()
                        val tint by animateColorAsState(
                            when {
                                vm.selected == i -> Color(0x5C007AFF)
                                i in last -> Color(0x4DF2C14E)
                                else -> Color.Transparent
                            }, label = "sq",
                        )
                        Box(
                            Modifier.weight(1f).fillMaxHeight()
                                .background(if ((row + col) % 2 == 0) theme.light else theme.dark)
                                .background(tint),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (check == i) Box(Modifier.fillMaxSize().background(
                                Brush.radialGradient(listOf(Color(0xB3FF3B30), Color.Transparent))))
                            if (i in targets) {
                                if (piece.isEmpty()) Box(Modifier.fillMaxSize(0.28f).clip(CircleShape).background(Color(0x33000000)))
                                else Box(Modifier.fillMaxSize(0.92f).border(4.dp, Color(0x33000000), CircleShape))
                            }
                        }
                    }
                }
            }
        }

        // Слой 2: фигуры
        board.forEachIndexed { i, piece ->
            if (piece.isEmpty()) return@forEachIndexed
            val dragging = i == dragFrom
            val animating = animMove?.second == i
            Image(
                painterResource(pieceRes(piece)), null,
                Modifier
                    .zIndex(if (dragging) 2f else if (animating) 1f else 0f)
                    .offset {
                        val am = animMove
                        val x: Float
                        val y: Float
                        when {
                            dragging -> { x = dragPos.x - sqPx / 2; y = dragPos.y - sqPx / 2 }
                            am != null && am.second == i -> {
                                val k = 1f - progress.value
                                x = (vm.screenCol(i) + (vm.screenCol(am.first) - vm.screenCol(i)) * k) * sqPx
                                y = (vm.screenRow(i) + (vm.screenRow(am.first) - vm.screenRow(i)) * k) * sqPx
                            }
                            else -> { x = vm.screenCol(i) * sqPx; y = vm.screenRow(i) * sqPx }
                        }
                        IntOffset(x.roundToInt(), y.roundToInt())
                    }
                    .size(sqDp)
                    .graphicsLayer {
                        val k = if (dragging) 1.2f else 1f
                        scaleX = k; scaleY = k
                        rotationZ = if (rotateBlack && piece[0] == 'b') 180f else 0f
                    }
                    .padding(sqDp * 0.04f),
            )
        }

        // Слой 3: стрелки — подсказка; в разборе сыгранный ход (цвет ошибки) и лучший (зелёный)
        val arrows = vm.arrows
        if (arrows.isNotEmpty()) Canvas(Modifier.fillMaxSize().zIndex(3f)) {
            val sq = size.width / 8
            fun center(i: Int) = Offset((vm.screenCol(i) + 0.5f) * sq, (vm.screenRow(i) + 0.5f) * sq)
            for (arrow in arrows) {
                val f = GameViewModel.index(arrow.uci.substring(0, 2)) ?: continue
                val t = GameViewModel.index(arrow.uci.substring(2, 4)) ?: continue
                val color = when (arrow.kind) {
                    GameViewModel.ArrowKind.Hint -> p.accent.copy(alpha = 0.8f)
                    GameViewModel.ArrowKind.Best -> Color(0xD934C759)
                    GameViewModel.ArrowKind.Played -> (MarkColors[arrow.mark] ?: Color(0xFF8E8E93)).copy(alpha = 0.8f)
                }
                val a = center(f)
                val b = center(t)
                val d = b - a
                val u = d / d.getDistance()
                val head = sq * 0.42f
                drawLine(color, a, b - u * head * 0.8f, strokeWidth = sq * 0.16f, cap = StrokeCap.Round)
                val n = Offset(-u.y, u.x) * (head * 0.6f)
                val base = b - u * head
                drawPath(Path().apply {
                    moveTo(b.x, b.y); lineTo(base.x + n.x, base.y + n.y); lineTo(base.x - n.x, base.y - n.y); close()
                }, color)
            }
        }

        // Слой 4: касания и перетаскивание.
        // Перетаскивание — только если палец сдвинулся, начав со своей фигуры.
        // Всё остальное, даже касание со сдвигом, — обычное нажатие на клетку, где палец коснулся.
        Box(
            Modifier.fillMaxSize().zIndex(10f)
                .pointerInput(sqPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val start = squareAt(down.position)
                        val slop = viewConfiguration.touchSlop
                        var dragging = false
                        var pos = down.position
                        while (true) {
                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            pos = ch.position
                            if (!ch.pressed) break
                            if (!dragging && (pos - down.position).getDistance() > slop && vm.canPick(start)) {
                                dragging = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.select(start)
                                dragFrom = start
                            }
                            if (dragging) {
                                dragPos = pos
                                ch.consume()
                            }
                        }
                        if (dragging) {
                            dragFrom = null
                            val t = squareAt(pos)
                            if (t != start && t in vm.targets(start)) {
                                dropped = GameViewModel.name(start) + GameViewModel.name(t)
                                vm.tap(t)
                            }
                        } else {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.tap(start)
                        }
                    }
                }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewGameSheet(vm: GameViewModel, onDismiss: () -> Unit, onStats: () -> Unit, onAbout: () -> Unit) {
    val p = LocalPalette.current
    var color by remember { mutableStateOf<Boolean?>(vm.playerIsWhite) }
    var level by remember { mutableStateOf(vm.level) }
    var engine by remember { mutableStateOf(vm.vsEngine) }
    var clock by remember { mutableIntStateOf(vm.clockMinutes) }
    var inc by remember { mutableIntStateOf(vm.clockInc) }
    var hints by remember { mutableStateOf(vm.showHints) }
    var chances by remember { mutableStateOf(vm.showChances) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = p.background, dragHandle = {
        Box(Modifier.padding(top = 8.dp).size(36.dp, 5.dp).clip(CircleShape).background(p.separator))
    }) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Text(tr("Новая партия", "New game", "Jauna partija"), color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp, bottom = 20.dp))

            SectionTitle(tr("Соперник", "Opponent", "Pretinieks"))
            Segmented(listOf("Stockfish" to true, tr("Вдвоём", "Two players", "Divatā") to false), engine) { engine = it }

            if (!engine) {
                Text(tr("Положите телефон на стол между собой. Чёрные садятся сверху — их сторона развёрнута к ним.", "Put the phone on the table between you. Black sits at the top — their side faces them.", "Nolieciet tālruni uz galda starp jums. Melnie sēž augšpusē — viņu puse ir pagriezta pret viņiem."),
                    color = p.secondary, fontSize = 15.sp, modifier = Modifier.padding(start = 4.dp, top = 12.dp))
                Spacer(Modifier.height(24.dp))
                SectionTitle(tr("Часы", "Clock", "Pulkstenis"))
                Segmented(listOf(tr("Без часов", "No clock", "Bez pulksteņa") to 0, tr("5 мин", "5 min", "5 min") to 5, tr("10 мин", "10 min", "10 min") to 10, tr("15 мин", "15 min", "15 min") to 15), clock) { clock = it }
                if (clock > 0) {
                    Spacer(Modifier.height(16.dp))
                    SectionTitle(tr("Добавка за ход", "Increment per move", "Pielikums par gājienu"))
                    Segmented(listOf(tr("Нет", "None", "Nav") to 0, tr("+2 с", "+2 s", "+2 s") to 2, tr("+3 с", "+3 s", "+3 s") to 3, tr("+5 с", "+5 s", "+5 s") to 5), inc) { inc = it }
                }
            } else {
                Spacer(Modifier.height(24.dp))
                SectionTitle(tr("Играю", "I play", "Spēlēju"))
                Segmented(listOf(tr("Белыми", "White", "Ar baltajiem") to true, tr("Случайно", "Random", "Nejauši") to null, tr("Чёрными", "Black", "Ar melnajiem") to false), color) { color = it }

                Spacer(Modifier.height(24.dp))
                SectionTitle(tr("Сила", "Strength", "Spēks"))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface)) {
                    GameViewModel.Levels.forEachIndexed { n, l ->
                        if (n > 0) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
                        Row(
                            Modifier.fillMaxWidth().clickable { level = l }.padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(l.name, color = p.text, fontSize = 17.sp, modifier = Modifier.weight(1f))
                            if (l == level) Text("✓", color = p.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            SectionTitle(tr("Помощь", "Help", "Palīdzība"))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface)) {
                ToggleRow(tr("Подсказки", "Hints", "Padomi"), tr("Кнопка, которая показывает лучший ход", "A button that shows the best move", "Poga, kas parāda labāko gājienu"), hints) { hints = it }
                Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
                ToggleRow(tr("Шансы на победу", "Winning chances", "Uzvaras iespējas"),
                    if (engine) tr("Оценка Stockfish вверху экрана", "Stockfish evaluation at the top of the screen", "Stockfish novērtējums ekrāna augšā") else tr("Stockfish оценивает каждый ход — расходует батарею", "Stockfish evaluates every move — uses battery", "Stockfish novērtē katru gājienu — tērē akumulatoru"),
                    chances) { chances = it }
            }

            Spacer(Modifier.height(28.dp))
            Pill(tr("Начать", "Start", "Sākt"), Modifier.fillMaxWidth(), filled = true) {
                vm.newGame(color, level, engine, clock, hints, chances, inc)
                onDismiss()
            }

            // Оформление применяется сразу, без новой партии
            Spacer(Modifier.height(32.dp))
            SectionTitle(tr("Доска", "Board", "Dēlis"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BoardThemes.forEachIndexed { n, t ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.noRippleClick { vm.setTheme(n) }) {
                        Column(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))
                            .border(if (vm.themeIndex == n) 3.dp else 0.dp,
                                if (vm.themeIndex == n) p.accent else Color.Transparent, RoundedCornerShape(12.dp))) {
                            for (r in 0..1) Row(Modifier.weight(1f)) {
                                for (c in 0..1) Box(Modifier.weight(1f).fillMaxHeight()
                                    .background(if ((r + c) % 2 == 0) t.light else t.dark))
                            }
                        }
                        Text(t.name, color = if (vm.themeIndex == n) p.text else p.secondary, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface)) {
                ToggleRow(tr("Тёмная доска в тёмной теме", "Dark board in dark theme", "Tumšs dēlis tumšajā motīvā"), tr("Когда на телефоне включена тёмная тема", "When the phone uses the dark theme", "Kad tālrunī ieslēgts tumšais motīvs"), vm.autoDarkBoard) {
                    vm.setAutoDark(it)
                }
                Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
                ToggleRow(tr("Проверять обновления", "Check for updates", "Pārbaudīt atjauninājumus"),
                    tr("Раз в день спрашивает GitHub, есть ли новая версия", "Asks GitHub once a day whether there is a new version",
                        "Reizi dienā pārbauda GitHub, vai ir jauna versija"), vm.checkUpdates) { vm.changeCheckUpdates(it) }
            }

            Spacer(Modifier.height(24.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface)) {
                LinkRow(tr("Статистика", "Statistics", "Statistika"), onStats)
                Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
                LinkRow(tr("О программе", "About", "Par programmu"), onAbout)
                // Язык приложения задаётся в Android 13+ (системный экран «Язык приложения»).
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    val ctx = LocalContext.current
                    Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
                    LinkRow(tr("Язык", "Language", "Valoda") + " · " + tr("Русский", "English", "Latviešu")) {
                        ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS,
                            android.net.Uri.fromParts("package", ctx.packageName, null)))
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkRow(title: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = p.text, fontSize = 17.sp, modifier = Modifier.weight(1f))
        Text("›", color = p.secondary, fontSize = 22.sp)
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().noRippleClick { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 17.sp)
            Text(subtitle, color = p.secondary, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onChange, colors = SwitchDefaults.colors(
            checkedTrackColor = Color(0xFF34C759), checkedThumbColor = Color.White,
            uncheckedTrackColor = p.fill, uncheckedBorderColor = Color.Transparent, uncheckedThumbColor = Color.White))
    }
}

/**
 * Разбор партии на доске: доска показывает позицию перед выбранным ходом, стрелки —
 * сыгранный ход (цветом ошибки) и лучший ход Stockfish (зелёным).
 */
@Composable
fun ReviewScreen(vm: GameViewModel, onShare: () -> Unit) {
    if (isWide() && vm.review != null) {
        Row(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                Board(vm, modifier = Modifier.weight(1f, fill = false))
            }
            Spacer(Modifier.width(20.dp))
            ReviewPanel(vm, onShare, Modifier.weight(1f), withBoard = false)
        }
    } else ReviewPanel(vm, onShare, Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp), withBoard = true)
}

@Composable
private fun ReviewPanel(vm: GameViewModel, onShare: () -> Unit, modifier: Modifier, withBoard: Boolean) {
    val p = LocalPalette.current
    val s = vm.state
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Разбор партии", "Game review", "Partijas analīze"), color = p.text, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp, modifier = Modifier.weight(1f))
            Text(tr("Готово", "Done", "Gatavs"), color = p.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.closeReview() }.padding(8.dp))
        }
        val r = vm.review
        if (r == null || s == null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 24.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), color = p.accent, strokeWidth = 2.5.dp)
                Spacer(Modifier.width(12.dp))
                Text(tr("Stockfish проверяет каждый ход…", "Stockfish is checking every move…", "Stockfish pārbauda katru gājienu…"), color = p.secondary, fontSize = 16.sp)
            }
            return@Column
        }
        val names = if (vm.vsEngine) {
            if (vm.playerIsWhite) tr("Вы", "You", "Jūs") to "Stockfish" else "Stockfish" to tr("Вы", "You", "Jūs")
        } else tr("Белые", "White", "Baltie") to tr("Чёрные", "Black", "Melnie")
        for ((white, who) in listOf(true to names.first, false to names.second)) {
            val mine = r.filter { (it.ply % 2 == 0) == white }
            fun n(m: String) = mine.count { it.mark == m }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(who, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(90.dp))
                Text(listOf(
                    plural(n("??"), Triple("зевок", "зевка", "зевков"), "blunder" to "blunders", Triple("rupjā kļūda", "rupjās kļūdas", "rupjo kļūdu")),
                    plural(n("?"), Triple("ошибка", "ошибки", "ошибок"), "mistake" to "mistakes", Triple("kļūda", "kļūdas", "kļūdu")),
                    plural(n("?!"), Triple("неточность", "неточности", "неточностей"), "inaccuracy" to "inaccuracies", Triple("neprecizitāte", "neprecizitātes", "neprecizitāšu")),
                ).joinToString(" · "), color = p.secondary, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (withBoard) {
            Board(vm, modifier = Modifier.widthIn(max = MaxBoard).fillMaxWidth().align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(10.dp))
        }

        // Что за ход выбран
        val k = vm.reviewPly
        val m = r.getOrNull(k)
        val title = if (m == null) tr("Конец партии", "End of game", "Partijas beigas") + " · ${vm.result.replace("1/2-1/2", "½–½")}"
            else "${k / 2 + 1}.${if (k % 2 == 1) ".." else ""} ${m.san}${m.mark}"
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            NavButton("‹", enabled = k > 0) { vm.viewStep(-1) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, color = m?.mark?.let { MarkColors[it] } ?: p.text, fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(when {
                    m == null -> s.opening ?: " "
                    m.best != null -> tr("Лучше ${m.best} — зелёная стрелка", "Better: ${m.best} — green arrow", "Labāk ${m.best} — zaļā bulta")
                    m.mark.isNotEmpty() -> tr("Шансы упали на ${m.loss}%", "Chances dropped by ${m.loss}%", "Iespējas kritās par ${m.loss}%")
                    else -> tr("Хороший ход", "Good move", "Labs gājiens")
                }, color = p.secondary, fontSize = 13.sp, maxLines = 1)
            }
            NavButton("›", enabled = k < r.size) { vm.viewStep(1) }
        }
        Spacer(Modifier.height(8.dp))

        // Все ходы: нажатие показывает ход на доске
        val list = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(k) { if (k < r.size) list.animateScrollToItem((k / 2 - 2).coerceAtLeast(0)) }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("review_list").clip(RoundedCornerShape(12.dp)).background(p.surface), state = list) {
            items(r.chunked(2)) { pair ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("${pair[0].ply / 2 + 1}.", color = p.secondary, fontSize = 15.sp, modifier = Modifier.width(34.dp))
                    for (mv in pair) ReviewCell(mv, selected = mv.ply == k, Modifier.weight(1f)) { vm.selectReview(mv.ply) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(tr("Поделиться", "Share", "Dalīties"), Modifier.weight(1f), filled = false) { onShare() }
            Pill(tr("Готово", "Done", "Gatavs"), Modifier.weight(1f), filled = true) { vm.closeReview() }
        }
    }
}

@Composable
private fun ReviewCell(m: GameState.Reviewed, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(modifier.clip(RoundedCornerShape(8.dp)).background(if (selected) p.fill else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 5.dp)) {
        Row {
            Text(m.san, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (m.mark.isNotEmpty()) Text(m.mark, color = MarkColors[m.mark] ?: p.text, fontSize = 15.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 2.dp))
        }
        m.best?.let { Text(tr("лучше", "better", "labāk") + " $it", color = p.secondary, fontSize = 12.sp) }
    }
}

/** Итоги партий: против каждого уровня Stockfish и вдвоём. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsSheet(vm: GameViewModel, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    var confirmReset by remember { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE") val version = vm.statsVersion // перерисовать после сброса
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.background, dragHandle = {
            Box(Modifier.padding(top = 8.dp).size(36.dp, 5.dp).clip(CircleShape).background(p.separator))
        }) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Text(tr("Статистика", "Statistics", "Statistika"), color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp, bottom = 20.dp))
            val (rating, rated) = vm.rating
            SectionTitle(tr("Ваш рейтинг", "Your rating", "Jūsu reitings"))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface)
                .padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(if (rated == 0) "—" else "≈ $rating", color = p.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(when {
                    rated == 0 -> tr("Сыграйте партию против Stockfish", "Play a game against Stockfish", "Izspēlējiet partiju pret Stockfish")
                    rated < 10 -> plural(rated, Triple("партия", "партии", "партий"), "game" to "games", Triple("partija", "partijas", "partiju")) +
                        " · " + tr("пока очень приблизительно", "still very rough", "pagaidām ļoti aptuveni")
                    else -> plural(rated, Triple("партия", "партии", "партий"), "game" to "games", Triple("partija", "partijas", "partiju"))
                }, color = p.secondary, fontSize = 14.sp)
                Text(tr("Рейтинг Эло по партиям против Stockfish, по шкале программ CCRL — с рейтингом FIDE или lichess напрямую не сравнивается.",
                    "Elo rating from games against Stockfish, on the CCRL engine scale — not directly comparable with FIDE or lichess.",
                    "Elo reitings pēc partijām pret Stockfish, pēc programmu skalas CCRL — tieši nav salīdzināms ar FIDE vai lichess."),
                    color = p.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(24.dp))
            SectionTitle(tr("Против Stockfish", "Against Stockfish", "Pret Stockfish"))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface)) {
                GameViewModel.Levels.forEachIndexed { n, l ->
                    if (n > 0) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
                    val w = vm.stat("stat_${l.skill}_w"); val d = vm.stat("stat_${l.skill}_d"); val lo = vm.stat("stat_${l.skill}_l")
                    StatRow(l.name, if (w + d + lo == 0) tr("партий не было", "no games yet", "partiju nav bijis") else listOf(
                        plural(w, Triple("победа", "победы", "побед"), "win" to "wins", Triple("uzvara", "uzvaras", "uzvaru")),
                        plural(d, Triple("ничья", "ничьи", "ничьих"), "draw" to "draws", Triple("neizšķirts", "neizšķirti", "neizšķirtu")),
                        plural(lo, Triple("поражение", "поражения", "поражений"), "loss" to "losses", Triple("zaudējums", "zaudējumi", "zaudējumu"))).joinToString(" · "))
                }
            }
            Spacer(Modifier.height(24.dp))
            SectionTitle(tr("Вдвоём", "Two players", "Divatā"))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface)) {
                StatRow(tr("Белые победили", "White won", "Baltie uzvarēja"), plural(vm.stat("stat_two_white"), Triple("раз", "раза", "раз"), "time" to "times", Triple("reizi", "reizes", "reižu")))
                Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
                StatRow(tr("Чёрные победили", "Black won", "Melnie uzvarēja"), plural(vm.stat("stat_two_black"), Triple("раз", "раза", "раз"), "time" to "times", Triple("reizi", "reizes", "reižu")))
                Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
                StatRow(tr("Ничьи", "Draws", "Neizšķirti"), plural(vm.stat("stat_two_draw"), Triple("партия", "партии", "партий"), "game" to "games", Triple("partija", "partijas", "partiju")))
            }
            Text(tr("Считаются только законченные партии: мат, ничья, сдача, время.", "Only finished games count: checkmate, draw, resignation, time.", "Skaitās tikai pabeigtas partijas: mats, neizšķirts, padošanās, laiks."),
                color = p.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
            Spacer(Modifier.height(20.dp))
            Pill(tr("Сбросить статистику", "Reset statistics", "Atiestatīt statistiku"), Modifier.fillMaxWidth(), filled = false) { confirmReset = true }
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(tr("Сбросить статистику?", "Reset statistics?", "Atiestatīt statistiku?")) },
        text = { Text(tr("Все счётчики партий и рейтинг обнулятся. Отменить это нельзя.", "All game counters and the rating will be reset. This cannot be undone.", "Visi partiju skaitītāji un reitings tiks nodzēsti. To nevar atsaukt.")) },
        confirmButton = { TextButton({ vm.resetStats(); confirmReset = false }) { Text(tr("Сбросить", "Reset", "Atiestatīt"), color = Color(0xFFFF3B30)) } },
        dismissButton = { TextButton({ confirmReset = false }) { Text(tr("Отмена", "Cancel", "Atcelt")) } },
    )
}

@Composable
private fun StatRow(title: String, value: String) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = p.text, fontSize = 17.sp, modifier = Modifier.weight(1f))
        Text(value, color = p.secondary, fontSize = 15.sp)
    }
}

/** О программе: версия, из чего сделана, лицензии. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSheet(vm: GameViewModel, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val version = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
    var showLicense by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.background, dragHandle = {
            Box(Modifier.padding(top = 8.dp).size(36.dp, 5.dp).clip(CircleShape).background(p.separator))
        }) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Text(tr("Шахматы", "Chess", "Šahs"), color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp))
            Text(tr("Версия", "Version", "Versija") + " $version", color = p.secondary, fontSize = 15.sp, modifier = Modifier.padding(bottom = 20.dp))
            Pill(tr("Проверить обновления", "Check for updates", "Pārbaudīt atjauninājumus"), Modifier.fillMaxWidth(),
                filled = false) { vm.checkForUpdate(force = true) }
            vm.updateCheckResult?.let {
                Text(it, color = p.secondary, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
            }
            vm.update?.let { r ->
                Text(tr("Открыть страницу версии", "Open release page", "Atvērt versijas lapu"), color = p.accent, fontSize = 15.sp,
                    fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(r.url)))
                    }.padding(4.dp))
            }
            Spacer(Modifier.height(20.dp))
            SectionTitle(tr("Из чего сделана", "Built with", "No kā veidota"))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface)) {
                val parts = listOf(
                    Triple("Stockfish 19", tr("Шахматный движок · GPL-3.0", "Chess engine · GPL-3.0", "Šaha dzinējs · GPL-3.0"), "stockfishchess.org"),
                    Triple("shakmaty", tr("Правила шахмат (Rust) · GPL-3.0", "Chess rules (Rust) · GPL-3.0", "Šaha noteikumi (Rust) · GPL-3.0"), "github.com/niklasf/shakmaty"),
                    Triple("serde, serde_json", tr("Чтение и запись JSON (Rust) · MIT / Apache-2.0", "Reading and writing JSON (Rust) · MIT / Apache-2.0", "JSON lasīšana un rakstīšana (Rust) · MIT / Apache-2.0"), "serde.rs"),
                    Triple("Jetpack Compose", tr("Интерфейс Android · Apache-2.0", "Android interface · Apache-2.0", "Android saskarne · Apache-2.0"), "developer.android.com"),
                )
                parts.forEachIndexed { n, (name, what, site) ->
                    if (n > 0) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(name, color = p.text, fontSize = 17.sp)
                        Text(what, color = p.secondary, fontSize = 13.sp)
                        Text(site, color = p.secondary, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            SectionTitle(tr("Лицензия", "License", "Licence"))
            Text(tr(
                "Игра — свободная программа: её можно копировать, давать другим и изменять на условиях " +
                    "GNU General Public License версии 3 (GPL-3.0). Программа распространяется без каких-либо гарантий. " +
                    "Тот, кто дал вам игру, обязан по вашей просьбе дать и её исходный код.",
                "This game is free software: you can copy, share and modify it under the terms of the " +
                    "GNU General Public License version 3 (GPL-3.0). It comes with no warranty of any kind. " +
                    "Whoever gave you the game must also give you its source code if you ask.",
                "Spēle ir brīva programma: to var kopēt, dot citiem un mainīt saskaņā ar " +
                    "GNU General Public License 3. versiju (GPL-3.0). Programma tiek izplatīta bez jebkādām garantijām. " +
                    "Tam, kurš jums iedeva spēli, pēc jūsu lūguma jāiedod arī tās pirmkods.",
            ),
                color = p.text, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 4.dp))
            Text(tr("Исходный код", "Source code", "Pirmkods") + ": github.com/${Updates.REPO}", color = p.accent, fontSize = 15.sp,
                modifier = Modifier.padding(top = 10.dp, start = 4.dp).clickable {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/${Updates.REPO}")))
                })
            Spacer(Modifier.height(12.dp))
            Pill(if (showLicense) tr("Скрыть текст лицензии", "Hide license text", "Paslēpt licences tekstu") else tr("Текст лицензии GPL-3.0", "GPL-3.0 license text", "GPL-3.0 licences teksts"), Modifier.fillMaxWidth(),
                filled = false) { showLicense = !showLicense }
            if (showLicense) {
                // Склеить строки внутри абзацев: в файле они разбиты по 70 символов.
                val text = remember {
                    ctx.assets.open("COPYING.txt").bufferedReader().use { it.readText() }
                        .replace(Regex("(?<=\\S)\n(?=[ \\t]*\\S)"), " ")
                }
                Text(text, color = p.secondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}


@Composable
private fun <T> Segmented(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.fill).padding(3.dp)) {
        for ((label, value) in options) {
            val sel = selected == value
            Box(
                Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (sel) p.surface else Color.Transparent)
                    .noRippleClick { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = p.text, fontSize = 15.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text.uppercase(), color = LocalPalette.current.secondary, fontSize = 13.sp,
        letterSpacing = 0.3.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
}

/** Выбор фигуры при превращении. [rotated] — развернуть к игроку напротив. */
@Composable
fun PromotionOverlay(vm: GameViewModel, rotated: Boolean) {
    val p = LocalPalette.current
    val color = vm.movingColor
    Box(Modifier.fillMaxSize().background(Color(0x66000000)).noRippleClick { vm.pendingPromotion = emptyList() },
        contentAlignment = Alignment.Center) {
        Column(
            Modifier.rotate(if (rotated) 180f else 0f).padding(32.dp).clip(RoundedCornerShape(20.dp))
                .background(p.surface).noRippleClick {}.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(tr("Превратить пешку в", "Promote pawn to", "Pārvērst bandinieku par"), color = p.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (uci in vm.pendingPromotion) {
                    val piece = color + uci.last().uppercaseChar()
                    Image(painterResource(pieceRes(piece)), null,
                        Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)).background(p.fill)
                            .clickable { vm.play(uci) }.padding(4.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(tr("Отмена", "Cancel", "Atcelt"), color = p.accent, fontSize = 17.sp,
                modifier = Modifier.clickable { vm.pendingPromotion = emptyList() }.padding(8.dp))
        }
    }
}

fun pieceRes(code: String): Int = when (code) {
    "wK" -> R.drawable.w_k; "wQ" -> R.drawable.w_q; "wR" -> R.drawable.w_r
    "wB" -> R.drawable.w_b; "wN" -> R.drawable.w_n; "wP" -> R.drawable.w_p
    "bK" -> R.drawable.b_k; "bQ" -> R.drawable.b_q; "bR" -> R.drawable.b_r
    "bB" -> R.drawable.b_b; "bN" -> R.drawable.b_n; else -> R.drawable.b_p
}

fun evalText(s: GameState?): String? {
    s ?: return null
    s.evalMate?.let { return if (it > 0) tr("Мат белыми за $it", "White mates in $it", "Baltie matē $it gājienos") else tr("Мат чёрными за ${-it}", "Black mates in ${-it}", "Melnie matē ${-it} gājienos") }
    return s.evalCp?.let { "%+.1f".format(it / 100.0) }
}
