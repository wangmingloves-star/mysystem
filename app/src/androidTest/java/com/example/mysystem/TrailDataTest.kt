package com.example.mysystem

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.StringWriter
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TrailDataTest {
    private fun isolated(block:(AppDb)->Unit){
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(app.cacheDir,"trail-"+UUID.randomUUID()).apply{check(mkdir())}
        val ctx=object:ContextWrapper(app){override fun getFilesDir()=dir}
        try { AppDb(ctx).use(block) } finally { dir.deleteRecursively() }
    }
    private fun plan(db:AppDb)=db.insert("study_plans",mapOf("name" to "示例","daily_target_minutes" to 30,"prompt_time" to "09:30"))

    @Test fun originalVersionTwoMigratesWithoutTouchingSyncedRows()=isolated{db->
        val id=plan(db)
        val before=SyncRepository(db).snapshot().hashes
        val path=db.db.path!!
        db.close()
        SQLiteDatabase.openDatabase(path,null,SQLiteDatabase.OPEN_READWRITE).use { old->
            trailTables.asReversed().forEach{old.execSQL("DROP TABLE $it")}
            old.version=2
        }
        assertEquals(3,db.db.version)
        assertEquals(before,SyncRepository(db).snapshot().hashes)
        assertTrue(db.openSteps(id).isEmpty())
    }

    @Test fun stableNonRepeatingInvitesIncludingAfterPassing()=isolated { db->
        val day=LocalDate.now()
        val first=db.dailyInvite(day)
        assertEquals(first,db.dailyInvite(day))
        val seen=mutableSetOf(first.template)
        repeat(87){
            val next=db.dailyInvite(day,true)
            assertEquals(3,next.paths.distinct().size)
            assertTrue(next.question.endsWith("？"))
            assertTrue(seen.add(next.template))
        }
        assertEquals(first.template,db.dailyInvite(day,true).template)
        val service=Adventures(db)
        service.choose(day.toString(),first,0)
        val id=service.current(day.toString())!!.studyText("id")
        service.putDown(id)
        assertNull(service.current(day.toString()))
        assertTrue(db.query("SELECT * FROM ($timelineSql)").isEmpty())
    }

    @Test fun reminderSuppressionAndOneClickStart()=isolated {db->
        val now=ZonedDateTime.parse("2026-12-11T08:00:00+08:00[Asia/Shanghai]")
        val day=now.toLocalDate()
        val id=plan(db)
        db.addSteps(id,listOf(TrailStep("阶段","试试",day,15)),31,30)
        db.db.execSQL("UPDATE trail_plans SET gentle=1")
        assertEquals(1,studyAlarmRules(db,now).size)
        db.db.execSQL("UPDATE trail_plans SET rest_day=?",arrayOf(day.toString()))
        assertEquals(now.plusDays(3).withHour(9).withMinute(30).toInstant().toEpochMilli(),studyAlarmRules(db,now).values.single()["at"])
        db.db.execSQL("UPDATE trail_plans SET rest_day=NULL")
        val store=StudyStore(db)
        val draft=store.draft(id,day)
        store.edit(draft.studyText("id"),mapOf("minimum_done" to 1))
        assertTrue(id in db.startedOn(day))
        assertEquals(now.plusDays(3).withHour(9).withMinute(30).toInstant().toEpochMilli(),studyAlarmRules(db,now).values.single()["at"])
        db.startShort(db.nextStudy(day),day)
        val live=store.draft(id,day)
        assertEquals("running",live["timer_status"])
        assertEquals(2L,db.sessionOptions(live.studyText("id"))["target"])
        assertEquals(db.openSteps(id).first().id,db.sessionOptions(live.studyText("id"))["task_id"])
    }

    @Test fun backupExtensionsAndRunningTimeSurviveAndLegacyStillLoads()=isolated {db->
        val day=LocalDate.now()
        val pid=plan(db)
        db.addSteps(pid,listOf(TrailStep("试验","第一步",day,25)),127,30)
        db.addClue("找一个新地方")
        db.setDay(day,"mood","开心")
        db.dailyInvite(day)
        val service=StudyStore(db)
        val sid=service.draft(pid).studyText("id")
        service.timer(sid,"focus",System.currentTimeMillis()-60000L)
        db.linkSession(sid,db.openSteps(pid).first().id,2)
        val preference=Appearance(Scenery.Cyber, LightMode.Dark, day.toEpochDay())
        db.setPref(Appearance.KEY,preference.encode())
        val archive=BackupArchive(db)
        val text=StringWriter().also{archive.export(it)}.toString()
        assertEquals("running",db.get("study_sessions",sid)!!["timer_status"])
        db.setDay(day,"mood","平静")
        db.setPref(Appearance.KEY, Appearance().encode())
        val broken=JSONObject(text)
        broken.getJSONObject("androidTrailV1").getJSONArray("trail_tasks").getJSONObject(0).put("stage_id","missing")
        assertThrows(Exception::class.java){archive.restore(broken.toString().reader())}
        assertEquals("平静",db.dayState(day)["mood"])
        archive.restore(text.reader())
        assertEquals("开心",db.dayState(day)["mood"])
        assertEquals(preference, Appearance.decode(db.pref(Appearance.KEY)))
        assertEquals("第一步",db.openSteps(pid).single().title)
        assertEquals("paused",service.draft(pid)["timer_status"])
        assertTrue(service.draft(pid).studyNumber("timer_elapsed_ms").toLong()>=60000)
        val old=JSONObject(text)
        old.remove("androidTrailV1")
        archive.restore(old.toString().reader())
        assertEquals(Appearance(), Appearance.decode(db.pref(Appearance.KEY)))
        assertTrue(db.openSteps(pid).isEmpty())
        assertNotNull(db.get("study_sessions",sid))
    }

    @Test fun staleAutosaveAndPriorDayCannotOverwriteWork()=isolated{db->
        val service=StudyStore(db)
        val old=service.draft(null,LocalDate.now().minusDays(1))
        val id=old.studyText("id")
        service.edit(id,mapOf("product" to "原稿"))
        assertThrows(IllegalStateException::class.java){service.edit(id,mapOf("product" to "过期"),old.studyNumber("revision").toLong())}
        assertEquals(id,service.draft(null)["id"])
        assertNotEquals(id,service.draft(null,fresh=true)["id"])
        assertEquals("原稿",db.get("study_sessions",id)!!["product"])
    }
}
