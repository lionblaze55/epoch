package app.epoch.budget

import app.epoch.budget.core.Now
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pins "today" for tests, so they give the same results (and the same screenshots) whenever they run.
 * The fixture folders hold November and December 2026, so today is fixed at 16 December 2026.
 *
 * Call [pin] in @Before and [release] in @After. Time still moves forward from noon on that day, so
 * entries written during a test keep their order.
 */
object TestClock {
    val TODAY: LocalDate = LocalDate.of(2026, 12, 16)

    fun pin(today: LocalDate = TODAY) {
        val base = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val started = System.currentTimeMillis()
        Now.date = { today }
        Now.millis = { base + (System.currentTimeMillis() - started) }
    }

    fun release() = Now.reset()
}
