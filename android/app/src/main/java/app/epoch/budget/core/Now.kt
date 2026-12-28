package app.epoch.budget.core

import java.time.LocalDate

/**
 * The current date and time, in one place.
 *
 * Everything in the app that needs "today" or "now" asks here instead of calling LocalDate.now() or
 * System.currentTimeMillis() directly. In the app these are the real clock. Tests replace them (see
 * TestClock in the test folder) so that results don't depend on the day the tests happen to run.
 *
 * If you write new code that needs the date or time, use [date] and [millis]. Calling the system clock
 * directly will work in the app but makes tests break when the calendar moves on.
 */
object Now {
    @Volatile var date: () -> LocalDate = { LocalDate.now() }
    @Volatile var millis: () -> Long = { System.currentTimeMillis() }

    /** Back to the real clock. */
    fun reset() {
        date = { LocalDate.now() }
        millis = { System.currentTimeMillis() }
    }
}
