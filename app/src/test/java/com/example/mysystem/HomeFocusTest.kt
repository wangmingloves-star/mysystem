package com.example.mysystem

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HomeFocusTest {
    private val day = LocalDate.of(2026,12,13)
    private val step = TrailStep("第一章","查第一张图",day,10)
    private val next = NextStudy(null,null,step,step.title)
    @Test fun priorityAndRest() {
        assertTrue(showLearningFirst(next,day,accepted=false,scheduled=true))
        assertFalse(showLearningFirst(next,day,accepted=true,scheduled=true))
        assertFalse(showLearningFirst(next,day,accepted=false,scheduled=false))
        assertFalse(showLearningFirst(next.copy(step=null),day,false,true))
        assertFalse(showLearningFirst(next,day.minusDays(1),false,true))
        for (state in listOf("running","paused")) {
            assertTrue(showLearningFirst(next.copy(draft=mapOf("timer_status" to state)),day,true,false))
        }
    }
}
