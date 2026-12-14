package com.example.mysystem

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.util.UUID
import org.junit.*
import org.junit.Assert.*

class FootprintSearchTest {
    @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
    private val app=InstrumentationRegistry.getInstrumentation().targetContext
    private val folder=File(app.cacheDir,"search-"+UUID.randomUUID()).apply { check(mkdir()) }
    private val db=AppDb(object:ContextWrapper(app) { override fun getFilesDir()=folder })
    private val day=LocalDate.of(2026,3,2)

    @After fun close() { db.close(); folder.deleteRecursively() }

    @Test fun mediaDateAndLiteralSearchUseOneResultPerEntry() {
        fun media(n:Byte,type:String)=MediaFiles.stage(folder,byteArrayOf(n).inputStream(),type)
        val clip=media(3,"audio")+mapOf("machine_transcript" to "原稿", "edited_transcript" to "河边的鸟声")
        val id=db.saveNote("Echo 100%_晴天",day,null,listOf(media(1,"photo"),media(2,"photo"),clip))
        val later=db.saveNote("Echo 次日",day.plusDays(1),null,emptyList())
        assertEquals(listOf(later,id),db.findFootprints("echo").map{it["id"]})
        assertEquals(id,db.findFootprints("%_","随手记").single()["id"])
        val result=db.findFootprints("晴天","照片",day.toString(),day.toString()).single()
        assertEquals(2L,result["photos"])
        assertEquals(id,db.findFootprints("鸟声","录音").single()["id"])
        assertTrue(db.findFootprints("原稿").isEmpty())
        assertTrue(db.findFootprints("","照片",from=day.plusDays(1).toString()).isEmpty())
        db.update("notes",id,mapOf("deleted_at" to "2026-03-05T00:00:00Z"))
        assertTrue(db.findFootprints("","照片").isEmpty())
        assertTrue(db.findFootprints("","录音").isEmpty())
    }

    @Test fun savedRecordsOnlyAndLinkedMilestone() {
        db.setDay(day,"energy","还不错")
        db.setDay(day,"reflection","窗外的晚霞")
        assertEquals(day.toString(),db.findFootprints("晚霞","心情").single()["day"])
        val study=StudyStore(db)
        val id=study.draft(null,day).studyText("id")
        study.edit(id,mapOf("blocker" to "公式"))
        assertTrue(db.findFootprints("公式").isEmpty())
        study.save(id,mapOf("next_step" to "核对坐标"),"15")
        study.append(id,"补一个反例","manual_paste")
        for(q in listOf("公式","坐标","反例"))assertEquals(id,db.findFootprints(q,"学习").single()["id"])
        val clue=db.addClue("沿江走",day.minusDays(1))
        val service=Adventures(db)
        val log=service.custom(day.toString(),null,"看江面",false,clue)
        assertTrue(db.findFootprints("看江面").isEmpty())
        service.complete(log,"遇见晚霞",emptyList())
        assertEquals(log,db.findFootprints("晚霞","冒险").single()["id"])
        db.db.execSQL("DELETE FROM trail_seen WHERE clue_id=?",arrayOf(clue))
        assertTrue(db.hasRevisitedClue())
        db.insert("weekly_reviews",mapOf("week_start" to day.toString(),"next_step" to "晨读"))
        assertEquals(day.toString(),db.findFootprints("晨读","周小结").single()["day"])
        db.saveNote("去公园",day,Appointment(day.atTime(12,0)),emptyList())
        assertEquals(day.toString(),db.findFootprints("公园","提醒").single()["day"])
    }

    @Test fun calendarSearchIsExplicitAndReturnsToResultDay() {
        val note=db.saveNote("沿江散步",day,null,emptyList())
        ui.setContent { JournalTheme { JournalCalendar(db,{},day.plusMonths(1).toString()) } }
        ui.onNodeWithTag("footprint-query").assertDoesNotExist()
        ui.onNodeWithText("搜索足迹").performClick()
        ui.onNodeWithTag("footprint-query").performTextInput("散步")
        ui.onNode(hasText("随手记") and hasClickAction()).performScrollTo().performClick()
        val tag="hit-随手记-$note"
        ui.waitUntil(8000) { ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag(tag).performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithTag("footprint-query").assertDoesNotExist()
        ui.onNodeWithText("$day (周一) 的记录与约定").assertIsDisplayed()
        ui.onNodeWithText("沿江散步").performScrollTo().assertIsDisplayed()
    }
}
