package com.example.mysystem

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class StudyRestTest {
    private val friday=LocalDate.of(2026,12,11)
    private fun full(offset:Long):Row = mapOf("date" to friday.plusDays(offset).toString(),"actual_minutes" to 30)

    @Test fun weekendDoesNotCountOrInterruptAndTodayIsStillOpen() {
        val records=listOf(full(-1),full(0),full(1))
        assertEquals(2,studyStreak(records,30,friday.plusDays(2),31))
        assertEquals(2,studyStreak(records,30,friday.plusDays(3),31))
        assertEquals(3,studyStreak(records+listOf(full(3)),30,friday.plusDays(3),31))
        assertEquals(0,studyStreak(records,30,friday.plusDays(4),31))
    }

    @Test fun oneOffRestAndEmberBridgeAStreakButAnUnplannedGapBreaksIt() {
        val monday=friday.plusDays(3)
        val ember=mapOf("date" to monday.plusDays(1).toString(),"minimum_done" to 1,
            "blocker" to "缺资料","next_step" to "查目录")
        val records=listOf(full(0),ember,full(5))
        assertEquals(2,studyStreak(records,30,monday.plusDays(2),31,setOf(monday.toString())))
        assertEquals(1,studyStreak(records,30,monday.plusDays(2),31))
        assertEquals(0,studyStreak(emptyList(),30,monday,1))
        assertThrows(IllegalArgumentException::class.java){studyStreak(records,30,monday,0)}
    }
}
