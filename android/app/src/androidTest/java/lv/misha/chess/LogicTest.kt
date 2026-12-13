package lv.misha.chess

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LogicTest {
    @Test fun ratingMovesTowardResult() {
        val n = GameViewModel.LevelElo.getValue(0)
        // Ничья с равным соперником не меняет рейтинг
        assertEquals(1500.0, GameViewModel.newRating(1500f, 0, 1500.0, 0.5), 0.01)
        // Победа над сильным даёт почти весь K, поражение от сильного почти ничего не отнимает
        assertEquals(1240.0, GameViewModel.newRating(1200f, 0, n + 1000, 1.0), 0.5)
        assertEquals(1200.0, GameViewModel.newRating(1200f, 0, n + 1000, 0.0), 0.5)
        // После 20 партий шаг вдвое меньше
        assertEquals(10.0, GameViewModel.newRating(1500f, 20, 1500.0, 1.0) - 1500, 0.01)
    }

    @Test fun versionsCompareAsNumbers() {
        assertTrue(Updates.newer("1.10", "1.9"))
        assertTrue(Updates.newer("1.8", "1.7"))
        assertTrue(Updates.newer("2.0", "1.9.9"))
        assertFalse(Updates.newer("1.8", "1.8"))
        assertFalse(Updates.newer("1.7", "1.8"))
        assertFalse(Updates.newer("1.8", "1.8.0"))
    }
}
