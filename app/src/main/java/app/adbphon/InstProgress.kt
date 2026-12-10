package app.adbphon

/**
 * 10.12.2026:
 * общий расчёт хода установки для всех мест, где рисуется полоска (окно списка, окно из «Файлов», уведомление, тихая установка).
 * Чистые функции и [Clock] без Android: проверяются тестом.
 *
 * Полоска одного файла 0..1, только растёт:
 * - передача файла по байтам занимает первые [TRANSFER] (60%);
 * - пока система не ответила (ждёт нажатия «Установить» в системном окне, фаза 4): полоска МЕДЛЕННО ползёт от 60% по затухающей кривой
 *   к потолку [WAIT_CEIL] (78%, не доходя до 80%, чтобы настоящий ход сессии Android после нажатия никогда не шёл назад); за минуту около 75% пути;
 * - после нажатия идёт настоящий ход сессии Android (SessionInfo.progress: до 0,8 запись, дальше установка), он занимает 80..99%; если системного
 *   хода нет, шкала доползает к 99% от достигнутого значения;
 * - установка без сессии (ADB, root): подтверждения нет, сразу доползание от 60% к 99%;
 * - 100% только у итога.
 */
object InstProgress {
    const val TRANSFER = 0.6f
    const val WAIT_CEIL = 0.78f
    const val DONE_CEIL = 0.99f
    /** Постоянная времени ожидания нажатия: за 10 с заметный сдвиг (около 4-5 пунктов), за минуту около 75% пути до потолка. */
    const val WAIT_TAU_MS = 33_500.0
    /** Постоянная времени доползания к 99% после нажатия (или без сессии). */
    const val CRAWL_TAU_MS = 15_000.0

    /** Системная часть 0..1 из хода сессии [sys] (0..1, до 0,8 запись); -1 если системного хода нет, 0 пока идёт запись. */
    fun sysPart(sys: Float): Float = if (sys < 0f) -1f else ((sys - 0.8f) / 0.2f).coerceIn(0f, 1f)

    /** Ожидание нажатия: ход 0..1 по времени [ms] от начала ожидания (от 60% к [WAIT_CEIL]). */
    fun waitCreep(ms: Long): Float = TRANSFER + (WAIT_CEIL - TRANSFER) * (1f - Math.exp(-ms.coerceAtLeast(0L) / WAIT_TAU_MS).toFloat())

    /** Доползание к [DONE_CEIL] от значения [base] за [ms] мс. */
    fun crawl(base: Float, ms: Long): Float = base + (DONE_CEIL - base).coerceAtLeast(0f) * (1f - Math.exp(-ms.coerceAtLeast(0L) / CRAWL_TAU_MS).toFloat())

    /** Настоящий ход системы в полоске: 80..99% (0,8 это конец записи, 1,0 конец установки); null: хода нет или запись ещё не закончилась. */
    fun realStage(sys: Float): Float? {
        val sp = sysPart(sys)
        return if (sp < 0f || sys < 0.8f) null else 0.8f + (DONE_CEIL - 0.8f) * sp
    }

    /** Ход всего набора 0..1: [index] номер файла с 1, [total] число файлов. */
    fun overall(index: Int, total: Int, stage: Float): Float {
        val n = total.coerceAtLeast(1)
        return ((index.coerceAtLeast(1) - 1 + stage) / n).coerceIn(0f, 1f)
    }

    /** Показывать процент числом: когда он настоящий (байты передачи или ход системы после записи), а не расчётное ползание. */
    fun isReal(phase: Int, sys: Float): Boolean = (phase != 2 && phase != 4) || (sys > 0.8f)

    /**
     * Часы системного этапа одного файла: когда он начался, нажато ли «Установить» и с какого значения пошло доползание.
     * [session]: установка сессией Android (есть системное окно подтверждения); false: ADB или root, подтверждения нет.
     * Время передаётся снаружи (мс), чтобы тест не зависел от Android.
     */
    class Clock {
        @Volatile var session = false
        @Volatile private var startAt = -1L
        @Volatile private var confirmAt = -1L
        @Volatile private var base = TRANSFER

        val started: Boolean get() = startAt >= 0L

        /** Секунд от начала системного этапа (для подсказки), 0 если он не начался. */
        fun seconds(now: Long): Int = if (startAt < 0L) 0 else ((now - startAt) / 1000L).toInt()

        fun reset() { startAt = -1L; confirmAt = -1L; base = TRANSFER }

        /** Передача закончилась: система ждёт ответа (сессия) или ставит сама (без сессии). Повторный вход (2, потом 4) время не сбрасывает. */
        fun enter(now: Long) {
            if (startAt >= 0L) return
            startAt = now; base = TRANSFER
            confirmAt = if (session) -1L else now
        }

        /** Нажато «Установить» (система начала ставить): с текущего значения полоска идёт дальше, вниз не уходит. */
        fun confirm(now: Long) {
            if (startAt < 0L || confirmAt >= 0L || !session) return
            base = waitCreep(now - startAt); confirmAt = now
        }

        /** Ход файла 0..1: [phase] 0 подготовка, 1 передача, 3 OBB, 2 и 4 система; [frac] доля переданных байт; [sys] ход сессии или -1. */
        fun stage(phase: Int, frac: Float, sys: Float, now: Long): Float {
            if ((phase != 2 && phase != 4) || startAt < 0L) return frac.coerceIn(0f, 1f) * TRANSFER
            if (confirmAt < 0L) return waitCreep(now - startAt)
            val c = crawl(base, now - confirmAt)
            return maxOf(c, realStage(sys) ?: 0f, base).coerceAtMost(DONE_CEIL)
        }
    }
}
