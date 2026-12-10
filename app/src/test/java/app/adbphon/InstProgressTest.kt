package app.adbphon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 10.12.2026: ход полоски установки ([InstProgress]): передача 60%, ожидание нажатия медленно ползёт к 78%, после нажатия ход системы или доползание, назад не идёт. */
class InstProgressTest {
    private fun sessionClock(start: Long = 0L): InstProgress.Clock = InstProgress.Clock().also { it.session = true; it.enter(start) }

    @Test fun transferTakesFirstSixtyPercent() {
        val c = InstProgress.Clock().also { it.session = true }
        assertEquals(0f, c.stage(1, 0f, -1f, 0L), 0.001f)
        assertEquals(0.3f, c.stage(1, 0.5f, -1f, 0L), 0.001f)
        assertEquals(0.6f, c.stage(1, 1f, -1f, 0L), 0.001f)
    }

    @Test fun waitingForTapCreepsSlowlyAndNeverReachesEighty() {
        val c = sessionClock()
        val v0 = c.stage(4, 1f, 0.8f, 0L)
        val v10 = c.stage(4, 1f, 0.8f, 10_000L)
        val v30 = c.stage(4, 1f, 0.8f, 30_000L)
        val v60 = c.stage(4, 1f, 0.8f, 60_000L)
        val vHour = c.stage(4, 1f, 0.8f, 3_600_000L)
        assertEquals(0.6f, v0, 0.001f)
        assertTrue("за 10 с заметное движение", v10 - v0 >= 0.04f)
        assertTrue("растёт", v0 < v10 && v10 < v30 && v30 < v60)
        assertEquals("за минуту около 75% пути до потолка", 0.75f, v60, 0.01f)
        assertTrue("потолок ожидания 78%, не доходит до 80%", vHour <= 0.78f + 0.0001f && vHour > 0.77f)
    }

    @Test fun waitingIsMonotoneEveryHalfSecond() {
        val c = sessionClock()
        var prev = -1f
        for (ms in 0L..300_000L step 500L) { val v = c.stage(4, 1f, 0.8f, ms); assertTrue(v >= prev); prev = v }
    }

    @Test fun phaseTwoThenFourDoesNotRestartTheClock() {
        val c = sessionClock(1_000L)
        val a = c.stage(2, 1f, -1f, 6_000L)
        c.enter(6_000L)   // повторный вход (этап 4 после 2) время не сбрасывает
        val b = c.stage(4, 1f, -1f, 6_000L)
        assertEquals(a, b, 0.0001f)
    }

    @Test fun afterTapNeverGoesBackAndRealProgress() {
        val c = sessionClock()
        val before = c.stage(4, 1f, 0.8f, 12_000L)
        c.confirm(12_000L)
        // сразу после нажатия: то же значение (нет скачка вниз и вверх), и дальше только вверх
        assertEquals(before, c.stage(4, 1f, -1f, 12_000L), 0.0001f)   // система ещё не сообщила ход (первый ход придёт позже, он выше)
        var prev = before
        for (ms in 12_000L..140_000L step 500L) { val v = c.stage(2, 1f, -1f, ms); assertTrue(v >= prev - 1e-6f); prev = v }
        assertTrue(prev <= 0.99f + 0.0001f)
        // настоящий ход выше ожидания и доползания: идём по нему, 100% только у итога
        assertEquals(0.895f, c.stage(2, 1f, 0.9f, 12_100L), 0.01f)
        assertEquals(0.99f, c.stage(2, 1f, 1f, 12_100L), 0.001f)
    }

    @Test fun realProgressAboveWaitCeilingSoNoJumpBack() {
        // потолок ожидания (78%) ниже начала настоящего хода (80%): после нажатия полоска не может уйти назад
        val c = sessionClock()
        val atCeiling = c.stage(4, 1f, 0.8f, 3_600_000L)
        c.confirm(3_600_000L)
        val real = InstProgress.realStage(0.8f)!!
        assertTrue(real > atCeiling)
        assertTrue(c.stage(2, 1f, 0.8f, 3_600_000L) >= atCeiling)
    }

    @Test fun withoutSessionCrawlsToNinetyNineStraightAway() {
        // ADB и root: подтверждения нет, полоска сразу ползёт от 60% к 99%
        val c = InstProgress.Clock().also { it.session = false; it.enter(0L) }
        val a = c.stage(2, 1f, -1f, 0L)
        val b = c.stage(2, 1f, -1f, 15_000L)
        val d = c.stage(2, 1f, -1f, 300_000L)
        assertEquals(0.6f, a, 0.001f)
        assertTrue(a < b && b < d)
        assertTrue(d > 0.95f && d <= 0.99f + 0.0001f)
        c.confirm(5_000L)   // без сессии «нажатие» ничего не меняет
        assertEquals(b, c.stage(2, 1f, -1f, 15_000L), 0.0001f)
    }

    @Test fun realStageMapsLastTwentyPercent() {
        assertEquals(-1f, InstProgress.sysPart(-1f), 0f)
        assertEquals(0f, InstProgress.sysPart(0.5f), 0f)
        assertEquals(0.5f, InstProgress.sysPart(0.9f), 0.001f)
        assertEquals(null, InstProgress.realStage(-1f))
        assertEquals(null, InstProgress.realStage(0.5f))   // запись файла в сессию это не установка
        assertEquals(0.8f, InstProgress.realStage(0.8f)!!, 0.001f)
        assertEquals(0.99f, InstProgress.realStage(1f)!!, 0.001f)
    }

    @Test fun overallByFiles() {
        assertEquals(0.5f, InstProgress.overall(2, 2, 0f), 0.001f)
        assertEquals(0.75f, InstProgress.overall(2, 2, 0.5f), 0.001f)
        assertEquals(1f, InstProgress.overall(1, 1, 5f), 0.001f)
    }

    @Test fun percentShownOnlyWhenReal() {
        assertTrue(InstProgress.isReal(1, -1f))
        assertTrue(!InstProgress.isReal(4, -1f))
        assertTrue(!InstProgress.isReal(2, 0.8f))
        assertTrue(InstProgress.isReal(2, 0.9f))
    }
}
