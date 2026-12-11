package app.storm.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TodayHeadlineTest {
    @Test fun tasksComeFirst() {
        assertEquals("2 tasks left", todayHeadline(open = 2, done = 1, eventsLeft = 1, eventsTotal = 1, lessonsLeft = 3, lessonsTotal = 6))
    }

    @Test fun notAllDoneWhileLessonsAreLeft() {
        assertEquals("Tasks done, 3 lessons to go", todayHeadline(0, 2, 0, 0, lessonsLeft = 3, lessonsTotal = 6))
        assertEquals("3 lessons left", todayHeadline(0, 0, 1, 1, lessonsLeft = 3, lessonsTotal = 6))
        assertEquals("6 lessons today", todayHeadline(0, 0, 0, 0, lessonsLeft = 6, lessonsTotal = 6))
        assertEquals("1 lesson left", todayHeadline(0, 0, 0, 0, lessonsLeft = 1, lessonsTotal = 6))
    }

    @Test fun afterSchool() {
        assertEquals("All done for today", todayHeadline(0, 2, 0, 0, lessonsLeft = 0, lessonsTotal = 6))
        assertEquals("Tasks done, 1 event to go", todayHeadline(0, 2, 1, 1, lessonsLeft = 0, lessonsTotal = 6))
        assertEquals("Done for the day", todayHeadline(0, 0, 0, 0, lessonsLeft = 0, lessonsTotal = 6))
        assertEquals("Nothing planned", todayHeadline(0, 0, 0, 0))
    }
}
