package com.example.mysystem

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.StringWriter
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class TrailContinuityTest {
    private val day=LocalDate.of(2026,12,16) // Wednesday, formerly a clue resurfacing day.

    private fun isolated(test:(AppDb)->Unit){
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(app.cacheDir,"continuity-${UUID.randomUUID()}").apply { check(mkdir()) }
        val ctx=object:ContextWrapper(app){ override fun getFilesDir()=root }
        try { AppDb(ctx).use(test) } finally { root.deleteRecursively() }
    }

    private fun plan(db:AppDb)=db.insert("study_plans",mapOf("name" to "实验","daily_target_minutes" to 30))

    @Test fun runningThenPausedIncludingFreeFocusAndPreviousDay()=isolated { db->
        val id=plan(db)
        val store=StudyStore(db)
        db.addSteps(id,listOf(TrailStep("阅读","记录观察",day,25)),31,30)
        selectStudyPlan(db,id)
        val free=store.draft(null,day.minusDays(1)).studyText("id")
        store.timer(free,"focus",1000L)
        store.timer(free,"pause",61000L)
        val task=store.draft(id,day).studyText("id")
        store.edit(task,mapOf("product" to "今天的想法"))
        assertTrue(db.nextStudy(day).paused)
        assertNull(db.nextStudy(day).plan)
        assertEquals(free,db.nextStudy(day).draft?.get("id"))
        assertEquals(task,db.nextStudy(day,db.get("study_plans",id)).draft?.get("id"))
        assertThrows(IllegalStateException::class.java){db.startShort(db.nextStudy(day),day)}
        store.timer(task,"focus")
        assertTrue(db.nextStudy(day).running)
        assertEquals(task,db.nextStudy(day).draft?.get("id"))
        store.save(task,emptyMap(),"1")
        assertEquals(free,db.nextStudy(day).draft?.get("id"))
        val today=store.draft(null,day,true)
        assertNotEquals(free,today["id"])
        assertEquals(60000L,db.get("study_sessions",free)?.get("timer_elapsed_ms"))
        assertFalse(db.nextStudy(day).paused)
        store.save(today.studyText("id"),emptyMap(),"1")
        assertFalse(db.nextStudy(day).paused)
        assertEquals("draft",db.get("study_sessions",free)?.get("record_state"))
    }

    @Test fun continuingPausedTimerKeepsItsTargetAndTask()=isolated { db->
        val id=plan(db)
        val task=TrailStep("阶段","看图",day,15)
        db.addSteps(id,listOf(task),127,30)
        val store=StudyStore(db)
        val session=store.draft(id,day).studyText("id")
        val stepId=db.openSteps(id).single().id
        db.linkSession(session,stepId,15,false)
        store.timer(session,"focus",1000L)
        store.timer(session,"pause",61000L)
        selectStudyPlan(db,plan(db))
        val next=db.nextStudy(day)
        assertTrue(next.paused)
        db.startShort(next,day)
        assertTrue(db.nextStudy(day).running)
        assertEquals(stepId,db.sessionOptions(session)["task_id"])
        assertEquals(15L,db.sessionOptions(session)["target"])
        assertEquals(0L,db.sessionOptions(session)["countdown"])
        assertEquals(60000L,db.nextStudy(day).draft?.get("timer_elapsed_ms"))
        assertEquals(session,db.nextStudy(day.plusDays(1)).draft?.get("id"))
        store.draft(id,day.plusDays(1),fresh=true)
        assertEquals("paused",db.get("study_sessions",session)?.get("timer_status"))
        assertFalse(db.nextStudy(day.plusDays(1)).paused)
    }

    @Test fun messageFollowsItsPlanAndCanBeAdoptedOrSkippedWithoutRenamingTasks()=isolated { db->
        val store=StudyStore(db)
        for(adopt in listOf(true,false)){
            val id=plan(db)
            val selected=db.get("study_plans",id)!!
            db.addSteps(id,listOf(TrailStep("写作","任务 A",day,15),TrailStep("写作","任务 B",day,15)),31,30)
            val (first,second)=db.openSteps(id)
            val a=store.draft(id,day).studyText("id")
            db.linkSession(a,first.id,15)
            store.save(a,mapOf("next_step" to "核对图 2"),"15")
            assertEquals("核对图 2",db.nextStudy(day,selected).action)
            assertNull(db.nextStudy(day,selected).message)
            db.db.execSQL("UPDATE trail_tasks SET done=1 WHERE id=?",arrayOf(first.id))
            val next=db.nextStudy(day,selected)
            assertEquals(second.title,next.action)
            assertEquals(StudyMessage(a,"核对图 2"),next.message)
            val b=store.draft(id,day).studyText("id")
            val other=store.draft(plan(db),day).studyText("id")
            val message=checkNotNull(next.message)
            assertThrows(IllegalStateException::class.java){db.decideStudyMessage(other,message,true)}
            db.decideStudyMessage(b,message,adopt)
            assertNull(db.nextStudy(day,selected).message)
            assertEquals(if(adopt)message.text else second.title,db.nextStudy(day,selected).action)
            assertEquals(listOf(second),db.openSteps(id))
            assertEquals(message.text,db.get("study_sessions",a)?.get("next_step"))
            db.startShort(db.nextStudy(day,selected),day)
            assertEquals(second.id,db.sessionOptions(b)["task_id"])
            assertEquals(if(adopt)message.text else second.title,db.nextStudy(day,selected).action)
            store.save(b,emptyMap(),"2")
            assertNull(db.nextStudy(day,selected).message)
        }
    }

    @Test fun explicitRestIsRememberedWhenAnotherDayIsSelected()=isolated { db->
        val id=plan(db)
        db.setStudyRest(id,day,true)
        db.setStudyRest(id,day.plusDays(1),true)
        assertEquals(setOf(day.toString(),day.plusDays(1).toString()),db.studyRestDays(id))
        db.setStudyRest(id,day.plusDays(1),false)
        assertEquals(setOf(day.toString()),db.studyRestDays(id))
        assertTrue(db.studyRestDays(plan(db)).isEmpty())
    }

    @Test fun cluesNeverResurfaceAndOnlyAnExplicitLinkedStampResolvesThem()=isolated { db->
        val old=day.minusDays(8)
        val title="看看云"
        val source=db.saveNote(title,old,null,emptyList())
        val other=db.saveNote(title,old,null,emptyList())
        val first=db.addClue(title,old,source)
        val second=db.addClue(title,old,other)
        fun resolved(id:String)=db.query("SELECT resolved FROM trail_curiosity WHERE id=?",arrayOf(id)).single().studyFlag("resolved")
        val date=day.toString()
        assertNotNull(db.dailyInvite(day).template)
        assertNotNull(db.dailyInvite(day.plusDays(3)).template)
        db.db.execSQL("INSERT INTO trail_seen(day,clue_id) VALUES(?,?)",arrayOf(date,first))
        assertNull(db.dailyInvite(day).clue)
        val service=Adventures(db)
        val abandoned=service.custom(date,null,title,false,first)
        service.putDown(abandoned)
        assertFalse(resolved(first))
        val unrelated=service.custom(date,null,"还想试试「$title」吗？",false)
        service.complete(unrelated,"自创故事",emptyList())
        assertFalse(resolved(first))
        assertTrue(db.noteAdventureResults(source).isEmpty())
        val log=service.custom(date,null,"用四个词写云",false,first)
        service.rewrite(log,"画一朵云")
        assertTrue(db.noteAdventureResults(source).isEmpty())
        service.complete(log,"像一座山",emptyList())
        assertTrue(resolved(first))
        assertFalse(resolved(second))
        assertTrue(db.noteAdventureResults(other).isEmpty())
        val result=db.noteAdventureResults(source).single()
        assertEquals(log,result["id"])
        assertEquals("画一朵云",result["quest_text"])
        assertEquals("像一座山",result["completion_note"])
        val backup=BackupArchive(db)
        val text=StringWriter().also{ backup.export(it) }.toString()
        backup.restore(text.reader())
        assertEquals(result,db.noteAdventureResults(source).single())
    }
}
