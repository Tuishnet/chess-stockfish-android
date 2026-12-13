package lv.misha.chess

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Проверка интерфейса на настоящем приложении (с Rust-бэкендом и Stockfish).
 * Каждый тест начинает с чистых настроек: без сохранённой партии и статистики.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class GameUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = ctx.getSharedPreferences("game", Context.MODE_PRIVATE)
    private var scenario: ActivityScenario<MainActivity>? = null

    /** Запустить игру: [engine] — против Stockfish (белыми, «Новичок»), иначе вдвоём. */
    private fun launch(engine: Boolean, hints: Boolean = true) {
        prefs.edit().clear().putBoolean("engine", engine).putBoolean("white", true).putInt("level", 0)
            .putBoolean("hints", hints).putBoolean("chances", false).putBoolean("checkUpdates", false).commit()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntilAtLeastOneExists(hasTestTag("board"), 10_000)
        compose.waitForIdle()
    }

    @After fun close() { scenario?.close() }

    /** Нажать на клетку (белые внизу). */
    private fun ComposeTestRule.tap(square: String) {
        val file = square[0] - 'a'
        val rank = square[1] - '1'
        onNodeWithTag("board").performTouchInput {
            val sq = width / 8f
            click(Offset((file + 0.5f) * sq, (7 - rank + 0.5f) * sq))
        }
        waitForIdle()
        Thread.sleep(150) // ответ бэкенда приходит из другого потока
        waitForIdle()
    }

    private fun ComposeTestRule.move(uci: String) {
        tap(uci.substring(0, 2)); tap(uci.substring(2, 4))
    }

    private fun waitText(tag: String, text: String, ms: Long = 10_000) =
        compose.waitUntilAtLeastOneExists(hasTestTag(tag) and hasText(text), ms)

    @Test fun twoPlayersMoveAndOpeningName() {
        launch(engine = false)
        compose.move("e2e4")
        compose.move("e7e5")
        waitText("status_white", tr("Ваш ход", "Your move", "Jūsu gājiens"))
        compose.onNodeWithTag("status_black").assertTextEquals(tr("Ход соперника", "Opponent's move", "Pretinieka gājiens"))
        compose.onNodeWithTag("opening_white", useUnmergedTree = true)
            .assertTextEquals(tr("Открытая игра", "Open Game", "Atklātā spēle"))
    }

    @Test fun illegalMoveIsIgnored() {
        launch(engine = false)
        compose.move("e2e5") // пешка не ходит на три поля
        compose.onNodeWithTag("status_white").assertTextEquals(tr("Ваш ход", "Your move", "Jūsu gājiens"))
    }

    @Test fun foolsMateIsCountedAndReviewed() {
        launch(engine = false)
        for (m in listOf("f2f3", "e7e5", "g2g4", "d8h4")) compose.move(m)
        waitText("status_black", tr("Победа!", "Victory!", "Uzvara!"))
        compose.onNodeWithTag("status_white").assertTextEquals(tr("Мат", "Checkmate", "Mats"))
        assertEquals(1, prefs.getInt("stat_two_black", 0))
        // Разбор с помощью Stockfish
        compose.onNodeWithTag("review_white").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("review_list"), 30_000)
    }

    @Test fun resignNeedsTwoTaps() {
        launch(engine = false)
        compose.move("e2e4")
        compose.onNodeWithTag("resign_black").performClick()
        compose.onNodeWithTag("status_black").assertTextEquals(tr("Ваш ход", "Your move", "Jūsu gājiens"))
        compose.onNodeWithTag("resign_black").performClick()
        waitText("status_white", tr("Победа!", "Victory!", "Uzvara!"))
        assertEquals(1, prefs.getInt("stat_two_white", 0))
    }

    @Test fun gameSurvivesRestart() {
        launch(engine = false)
        compose.move("d2d4")
        waitText("status_black", tr("Ваш ход", "Your move", "Jūsu gājiens"))
        scenario?.recreate()
        compose.waitUntilAtLeastOneExists(hasTestTag("board"), 10_000)
        waitText("status_black", tr("Ваш ход", "Your move", "Jūsu gājiens"))
        waitText("opening_black", tr("Дебют ферзевой пешки", "Queen's Pawn Opening", "Dāmas bandinieka atklātne"))
    }

    @Test fun stockfishRepliesAndGivesHint() {
        launch(engine = true)
        compose.move("e2e4")
        // Stockfish ответил — снова ход игрока
        waitText("status", tr("Ваш ход", "Your move", "Jūsu gājiens"), 20_000)
        compose.onNodeWithTag("hint").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("hint") and hasText(tr("Скрыть", "Hide", "Paslēpt")), 20_000)
    }
}
