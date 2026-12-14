package com.example.mysystem

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TrailScheduleTest {
    private val friday=LocalDate.of(2026,12,11)

    @Test fun spreadsQuantitiesWithinBudgetAndSkipsWeekends() {
        val days=scheduleSteps(friday,friday.plusDays(5),31,30,5,listOf("书"),17)
        assertEquals(listOf(11,14,15,16),days.map{it.day.dayOfMonth})
        assertEquals(85,days.sumOf{it.minutes})
        assertTrue(days.all{it.minutes<=30})
        assertEquals("第 16–17 页",days.last().title)
    }

    @Test fun tightDeadlineNeverSilentlyRaisesDailyLoad() {
        val tasks=scheduleSteps(friday,friday,31,30,15,listOf("文献｜选文献","文献｜摘录","写作｜起草"))
        assertEquals("文献",tasks.first().stage)
        assertEquals("选文献",tasks.first().title)
        assertEquals(friday.plusDays(3),tasks.last().day)
        val shifted=shiftSteps(tasks,friday.plusDays(2),31)
        assertEquals(listOf(14,14,15),shifted.map{it.day.dayOfMonth})
        assertEquals(tasks.map{it.title},shifted.map{it.title})
    }

    @Test fun invalidInputNeverLoops() {
        assertThrows(IllegalArgumentException::class.java){scheduleSteps(friday,null,0,20,10,listOf("a"))}
        assertThrows(IllegalArgumentException::class.java){scheduleSteps(friday,null,127,10,20,listOf("a"))}
        assertThrows(IllegalArgumentException::class.java){scheduleSteps(friday,null,127,10,5,emptyList())}
        assertThrows(IllegalArgumentException::class.java){scheduleSteps(friday,null,127,10,5,listOf("a"),100001)}
    }
}
