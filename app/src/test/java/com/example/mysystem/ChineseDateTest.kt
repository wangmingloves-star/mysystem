package com.example.mysystem

import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class ChineseDateTest {
    private val now = LocalDateTime.parse("2026-12-11T13:30:00")
    private fun parse(s:String) = ChineseDate.parse(s, now, "09:00")

    @Test fun relativeAndWeeklyDatesPreserveLocalTime() {
        assertEquals(LocalDateTime.parse("2026-12-12T20:30:00"),parse("明天晚上8点半整理资料")?.at)
        assertEquals(Appointment(LocalDateTime.parse("2026-12-18T09:00:00"),"weekly",16),parse("每周五复习"))
        assertEquals(Appointment(LocalDateTime.parse("2026-12-12T09:00:00"),"daily"),parse("每天读书"))
    }
    @Test fun impossibleDatesAndInvalidClocksAreRejected() {
        assertNull(parse("2月30日")); assertNull(parse("今天 24:30")); assertNull(parse("完成草稿"))
        assertEquals(LocalDateTime.parse("2028-02-29T09:00:00"),parse("2.29 到期")?.at)
    }
}
