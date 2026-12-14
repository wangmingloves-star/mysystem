package com.example.mysystem

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.StringWriter
import java.time.LocalDate
import java.util.UUID
import org.junit.*
import org.junit.Assert.*

class GrowthGalleryTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private lateinit var store: AppDb
    private lateinit var scratch: File
    private val date = LocalDate.of(2026,12,12)

    @Before fun setup() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        scratch = File(app.cacheDir,"gallery-"+UUID.randomUUID()).apply { check(mkdir()) }
        store = AppDb(object : ContextWrapper(app) { override fun getFilesDir() = scratch })
    }

    @After fun finish() {
        store.close()
        scratch.deleteRecursively()
    }

    @Test fun groupedDaysAndFullBackupRestoreTwoWorlds() {
        store.setDay(date.minusDays(7),"rest",1)
        StudyStore(store).draft(null,date.minusDays(5))
        val quest = Adventures(store)
        quest.custom(date.minusDays(3).toString(),null,"未完成的冒险",false)
        store.saveNote("将来的安排",date.plusDays(1),null,emptyList())
        assertEquals(0,store.growthWorld(date).activeDays)
        store.setDay(date.minusDays(4),"mood","开心")
        store.setDay(date,"energy","想休息")
        store.setDay(date,"reflection","今天结束")
        store.saveNote("第一条",date,null,emptyList())
        store.saveNote("第二条",date,null,emptyList())
        quest.custom(date.toString(),null,"试试新路线",false)
        quest.complete(quest.current(date.toString())!!.studyText("id"),"",emptyList())
        store.insert("study_sessions",mapOf("date" to date.toString(),"record_state" to "saved",
            "timer_status" to "ended","original_snapshot_json" to "{}"))
        val hashes = SyncRepository(store).snapshot().hashes
        val history = store.growthWorld(date)
        assertEquals(2,history.activeDays)
        assertEquals(1,history.studyDays)
        assertEquals(1,history.adventureDays)
        assertEquals(1,history.journalDays)
        assertEquals(8,history.unlocks.size)
        assertEquals(date.minusDays(4),history.unlocks[Keepsake.Breeze])
        store.setPref(GROWTH_PREF+"scene","room")
        store.setPref(GROWTH_PREF+"window","hidden")
        store.setPref(GROWTH_PREF+"desk","start")
        val archive = BackupArchive(store)
        val backup = StringWriter().also { archive.export(it) }.toString()
        store.setPref(GROWTH_PREF+"window","journal")
        store.setPref(GROWTH_PREF+"desk","explore")
        store.setPref(GROWTH_PREF+"scene","map")
        archive.restore(backup.reader())
        store.close()
        val restored = store.growthWorld(date)
        assertEquals(history.days,restored.days)
        assertEquals(history.unlocks,restored.unlocks)
        assertEquals(GrowthScene.Room,restored.scene)
        assertEquals(Keepsake.Start,restored.at(Place.Desk))
        assertNull(restored.at(Place.Window))
        assertEquals(hashes,SyncRepository(store).snapshot().hashes)
    }

    @Test fun mapToCabinAndBackToSourceByChoice() {
        store.saveNote("不会自动显示的手记",date,null,emptyList())
        var visited: LocalDate? = null
        ui.setContent {
            JournalTheme(Appearance(Scenery.Forest,LightMode.Light)) {
                GrowthBanner(store,date.atTime(11,0),1,{}) { visited=it }
            }
        }
        ui.waitUntil(5000) { ui.onAllNodesWithText("已走过 1 天").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("打开成长世界").performClick()
        ui.onNodeWithContentDescription("查看繁花坡").assertExists()
        ui.onNodeWithText("不会自动显示的手记").assertDoesNotExist()
        ui.onNode(hasText("我的小屋") and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("布置窗台").performClick()
        ui.onNodeWithText("收起物品").performClick()
        assertNull(store.growthWorld(date).at(Place.Window))
        ui.onNodeWithContentDescription("布置窗台").performClick()
        ui.onNode(hasText("花草盆栽") and hasText("摆放")).performScrollTo().performClick()
        assertEquals(Keepsake.Journal,store.growthWorld(date).at(Place.Window))
        ui.onNode(hasText("山野地图") and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("查看繁花坡").performClick()
        ui.onNodeWithText("查看点亮那天 · $date").performClick()
        ui.runOnIdle { assertEquals(date,visited) }
    }
}
