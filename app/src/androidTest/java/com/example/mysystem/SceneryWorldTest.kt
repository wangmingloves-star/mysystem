package com.example.mysystem

import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import java.time.LocalDate
import java.io.File
import java.util.UUID

class SceneryWorldTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(app.cacheDir,"world-"+UUID.randomUUID()).apply { check(mkdirs()) }
    private val db = AppDb(object:ContextWrapper(app){override fun getFilesDir()=folder})
    private val day = LocalDate.of(2026,12,13)
    @After fun close() { db.close(); folder.deleteRecursively() }

    private fun save(name:String,node:SemanticsNodeInteraction) {
        if (InstrumentationRegistry.getArguments().getString("captureLayouts")!="true") return
        ui.waitForIdle()
        val image=node.captureToImage().asAndroidBitmap()
        File(app.cacheDir,"world-$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
    }

    @Test fun homeShowsAllOriginalLandscapesEvenWhenTheCabinIsSelected() {
        db.setPref(GROWTH_PREF + "scene", GrowthScene.Room.key)
        val config = Configuration(ui.activity.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
        }
        var choice by mutableStateOf(Appearance())
        ui.setContent {
            CompositionLocalProvider(LocalConfiguration provides config) {
                JournalTheme(choice) {
                    Box(Modifier.testTag("home-scenery").background(JournalPalette.paper).padding(16.dp)) {
                        HomeScenery(db, day.atTime(21, 0), 0) {}
                    }
                }
            }
        }
        fun waitForScene(scene: Scenery) {
            ui.waitUntil(8000) {
                ui.onAllNodesWithTag("art-${scene.id}", useUnmergedTree=true).fetchSemanticsNodes().size == 1
            }
            ui.onNodeWithTag("art-${scene.id}", useUnmergedTree=true).assertIsDisplayed()
            ui.onNodeWithText("今夜，慢一点").assertIsDisplayed()
            ui.onNodeWithText("Lv.1  觉醒者  ·  0 处足迹").assertIsDisplayed()
            ui.onNodeWithContentDescription("打开成长世界").assertDoesNotExist()
        }
        waitForScene(Scenery.Mountains)
        save("home-moonlight", ui.onNodeWithTag("home-scenery"))
        assertEquals(17, Scenery.entries.size)
        for (mode in listOf(LightMode.Light, LightMode.Dark)) {
            for (scene in Scenery.entries) {
                ui.runOnIdle { choice=Appearance(scene,mode) }
                waitForScene(scene)
            }
        }
        assertEquals(GrowthScene.Room, db.growthWorld(day).scene)
    }

    @Test fun everyThemeWorksOnMapAndInWindow() {
        val world=growthHistory(List(366) { GrowthDay(day.minusDays(365L-it),study=true,adventure=true,
            journal=true,custom=true,mood="平静",reflection=true) },day)
        var choice by mutableStateOf(Appearance())
        ui.setContent {
            JournalTheme(choice) {
                Column(Modifier.fillMaxWidth()) {
                    GrowthScene.entries.forEach { scene ->
                        WorldArtwork(world.copy(scene=scene),14,Modifier.fillMaxWidth().aspectRatio(640f/420))
                    }
                }
            }
        }
        for (mode in listOf(LightMode.Light,LightMode.Dark)) {
            for(scene in Scenery.entries) {
                ui.runOnIdle { choice=Appearance(scene,mode) }
                ui.waitUntil(8000) { ui.onAllNodesWithTag("art-${scene.id}").fetchSemanticsNodes().size==2 }
                ui.onAllNodesWithTag("art-${scene.id}")[0].assertIsDisplayed()
                ui.onAllNodesWithTag("art-${scene.id}")[1].assertIsDisplayed()
            }
        }
        assertEquals(366,world.activeDays)
    }

    @Test fun populatedGallerySwitchesWithoutChangingWorld() {
        for (i in 0L..92L) if(i!=24L) db.saveNote("学习手记",day.minusDays(i),null,emptyList())
        db.setDay(day,"mood","平静")
        db.setDay(day,"reflection","听见一只鸟在树梢唱歌")
        val quests=Adventures(db)
        val id=quests.custom(day.minusDays(2).toString(),null,"去树林散步",false)
        quests.complete(id,"发现一条小路",emptyList())
        for(i in 0L..18L) {
            val study = StudyStore(db)
            val draft=study.draft(null,day.minusDays(i))
            study.save(draft.studyText("id"),mapOf("product" to "读完一节"),"20")
        }
        var appearance by mutableStateOf(Appearance(Scenery.Mountains,LightMode.Light))
        ui.setContent {
            JournalTheme(appearance) {
                Box(Modifier.fillMaxWidth().testTag("banner")){
                    GrowthBanner(db, day.atTime(9,0),112,{}){}
                }
            }
        }
        ui.waitUntil(8000){ ui.onAllNodesWithText("已走过 92 天").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("打开成长世界").performClick()
        ui.onNodeWithContentDescription("查看引路灯塔").assertIsDisplayed()
        save("map",ui.onNode(isDialog()))
        ui.onNode(hasText("我的小屋") and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("布置书架").assertIsDisplayed()
        save("room",ui.onNode(isDialog()))
        ui.runOnIdle{appearance=Appearance(Scenery.Space,LightMode.Dark)}
        ui.waitUntil(10000){ui.onAllNodesWithTag("art-space").fetchSemanticsNodes().isNotEmpty()}
        save("room-night",ui.onNode(isDialog()))
        ui.onNodeWithContentDescription("关闭成长世界").performClick()
        assertEquals(GrowthScene.Room,db.growthWorld(day).scene)
        assertEquals(92,db.growthWorld(day).activeDays)
    }
}
