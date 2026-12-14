package com.example.mysystem

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate
import androidx.compose.runtime.*

class DesktopLayoutTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: AppDb
    private lateinit var directory: File

    @Before fun setUp() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val tag = "desktop-layout-" + UUID.randomUUID()
        directory = File(app.cacheDir, tag).apply { mkdirs() }
        db = AppDb(object : ContextWrapper(app) {
            override fun getFilesDir() = directory
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("$tag-$name", mode)
        })
    }

    @After fun finish() { db.close(); directory.deleteRecursively() }

    @Test fun wideNavigationPreservesCurrentPageBehindAdventure() {
        val configuration = Configuration(ui.activity.resources.configuration).apply { screenWidthDp = 1080 }
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalConfiguration provides configuration) {
                JournalTheme { Box(Modifier.size(1080.dp, 860.dp).testTag("workspace")) { Workspace(db, ui.activity) } }
            }
        }
        ui.waitUntil(5000) { ui.onAllNodesWithText("Lv.1 觉醒者 · 已存本机").fetchSemanticsNodes().isNotEmpty() }
        fun tab(label: String) = ui.onNode(hasText(label) and hasClickAction())
        val today = tab("今天").getUnclippedBoundsInRoot()
        val calendar = tab("足迹").getUnclippedBoundsInRoot()
        org.junit.Assert.assertEquals(today.left, calendar.left)
        org.junit.Assert.assertTrue(calendar.top > today.bottom)

        tab("足迹").performClick()
        ui.onNodeWithText("沿着日期，重访走过的路。").assertIsDisplayed()
        if (InstrumentationRegistry.getArguments().getString("captureLayouts") == "true") {
            val cache = ui.activity.cacheDir
            val bitmap = ui.onNodeWithTag("workspace").captureToImage().asAndroidBitmap()
            File(cache, "wide-calendar.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        tab("冒险").performClick()
        ui.onNodeWithText("今日邀请").assertIsDisplayed()
        ui.onNodeWithText("图鉴 (0)").performClick()
        ui.onNodeWithText("添专属卡").assertIsDisplayed()
        ui.activity.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
        ui.onNodeWithText("沿着日期，重访走过的路。").assertIsDisplayed()
    }
    @Test fun nightPhoneFirstStepAndReturnVisit(){
        val config=Configuration(ui.activity.resources.configuration).apply{
            screenWidthDp=360
            uiMode=(uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        val pid=db.insert("study_plans",mapOf("name" to "阅读","daily_target_minutes" to 25))
        db.addSteps(pid,listOf(TrailStep("开篇","读第一节",LocalDate.now(),20)),127,25)
        ui.setContent {
            CompositionLocalProvider(LocalConfiguration provides config,LocalDensity provides Density(2.5f,1.25f)){
                JournalTheme { Box(Modifier.size(360.dp,800.dp).testTag("night")){Workspace(db,ui.activity)} }
            }
        }
        ui.waitUntil(8000){ui.onAllNodesWithText("读第一节").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("先做两分钟").assertIsDisplayed()
        if (InstrumentationRegistry.getArguments().getString("captureLayouts") == "true") {
            val bitmap=ui.onNodeWithTag("night").captureToImage().asAndroidBitmap()
            File(ui.activity.cacheDir,"night.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        }
        ui.onNodeWithText("先做两分钟").performClick()
        ui.waitUntil(8000){ui.onAllNodesWithText("暂停").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("暂停").assertIsDisplayed().performClick()
        ui.onNodeWithText("做了什么").performScrollTo().performTextInput("看完序言")
        ui.onNode(hasText("今天") and hasClickAction()).performClick()
        ui.waitUntil(5000){db.list("study_sessions").any{it["product"]=="看完序言"}}
        ui.onNodeWithText("继续专注").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithText("暂停").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("暂停").performClick()
        ui.waitUntil(5000){db.list("study_sessions").any{it["timer_status"]=="paused"}}
        val draft=db.list("study_sessions").single()
        assertEquals("看完序言",draft["product"])
        assertEquals(2L,db.sessionOptions(draft.studyText("id"))["target"])
    }

    @Test fun themePreviewCanBeCancelledOrApplied() {
        ui.setContent { Workspace(db,ui.activity) }
        ui.waitUntil(10000) { ui.onAllNodesWithText("随手记").fetchSemanticsNodes().isNotEmpty() }
        fun choose(name: String) = ui.onNode(hasText(name) and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("风景与配色").performClick()
        choose("幻想")
        choose("宇宙漫游")
        choose("深色")
        ui.onNodeWithContentDescription("取消预览").performClick()
        assertEquals("",db.pref(Appearance.KEY))
        ui.onNodeWithContentDescription("设置与备份").performClick()
        ui.onNodeWithText("风景与配色").performClick()
        choose("艺术")
        choose("梵高星夜")
        choose("深色")
        choose("每日换景")
        ui.onNodeWithText("应用").performClick()
        ui.waitForIdle()
        val saved=Appearance.decode(db.pref(Appearance.KEY))
        assertEquals(Scenery.Starry,saved.on(LocalDate.now()))
        assertEquals(LightMode.Dark,saved.mode)
        assertNotNull(saved.firstDay)
        ui.onNodeWithText("梵高星夜 · 每日换景").assertIsDisplayed()
    }

    @Test fun compactPhoneKeepsThemeControlsReachableAtLargeFont() {
        val config = Configuration(ui.activity.resources.configuration).apply {
            screenWidthDp = 320
            screenHeightDp = 570
        }
        ui.setContent {
            CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides Density(2.5f,1.6f)) {
                Box(Modifier.size(320.dp,570.dp)) {
                    var draft by remember { mutableStateOf(Appearance()) }
                    JournalTheme(draft) {
                        AppearancePicker(draft, LocalDate.now(), { draft=it }, {}, {})
                    }
                }
            }
        }
        val title=ui.onNodeWithText("风景与配色").getUnclippedBoundsInRoot()
        val button=ui.onNodeWithText("应用").getUnclippedBoundsInRoot()
        assertTrue(title.right<=button.left)
        ui.onNodeWithText("幻想").performScrollTo().performClick()
        ui.onNodeWithText("奶娃捧腹").performScrollTo().performClick()
        ui.onNode(hasText("奶娃捧腹") and hasClickAction()).assertIsSelected()
        ui.onNodeWithText("应用").assertIsDisplayed()
    }

    @Test fun allSceneIllustrationsRenderInBothModes() {
        var dark by mutableStateOf(false)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1.125f)) {
                JournalTheme(Appearance(mode=if(dark)LightMode.Dark else LightMode.Light)) {
                    Column(Modifier.size(960.dp,2130.dp).testTag("illustrations").background(JournalPalette.paper)
                        .padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        for(pair in Scenery.entries.chunked(2)) {
                            Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                for(scene in pair) {
                                    val colors=scene.colors(dark)
                                    Column(Modifier.weight(1f).clip(RoundedCornerShape(17.dp)).background(colors.surface)) {
                                        SceneryArt(scene,scene.lowLight(dark,LightMode.System,12),
                                            Modifier.fillMaxWidth().weight(1f))
                                        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),
                                            verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                                            Text(scene.title,Modifier.weight(1f),fontSize=20.sp,color=colors.ink)
                                            for(color in listOf(colors.pine,colors.amber,colors.pineSoft)){
                                                Spacer(Modifier.padding(start=7.dp).size(17.dp).background(color,
                                                    androidx.compose.foundation.shape.CircleShape))
                                            }
                                        }
                                    }
                                }
                                if (pair.size == 1) Column(Modifier.weight(1f).fillMaxHeight().padding(20.dp),
                                    verticalArrangement=Arrangement.Center) {
                                    Text("我的系统",color=JournalPalette.pine,fontSize=28.sp)
                                    Text("${Scenery.entries.size} 套主题   /   ${if(dark) "深色" else "浅色"}",
                                        color=JournalPalette.muted,fontSize=18.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        for(mode in listOf(false,true)){
            ui.runOnIdle { dark=mode }
            ui.waitForIdle()
            ui.waitUntil(10000) {
                Scenery.entries.all { ui.onAllNodesWithTag("art-${it.id}").fetchSemanticsNodes().size==1 }
            }
            Scenery.entries.forEach { ui.onNodeWithText(it.title).assertExists() }
            if(InstrumentationRegistry.getArguments().getString("captureLayouts")=="true"){
                val bitmap=ui.onNodeWithTag("illustrations").captureToImage().asAndroidBitmap()
                File(ui.activity.cacheDir,if(mode)"gallery-night.png" else "gallery.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG,100,it)
                }
            }
        }
    }

    @Test fun editablePlanOnlyCommitsOnConfirmation(){
        val pid=db.insert("study_plans",mapOf("name" to "论文","daily_target_minutes" to 40))
        ui.setContent { JournalTheme {
            var open by remember {mutableStateOf(true)}
            if(open)PlannerDialog(db,db.get("study_plans",pid)!!,close={open=false}){open=false}
        } }
        ui.onNodeWithText("预览安排").performClick()
        assertTrue(db.openSteps(pid).isEmpty())
        ui.onAllNodesWithText("具体任务")[0].performTextReplacement("确定研究问题")
        ui.onNodeWithText("确认排期").performClick()
        ui.waitForIdle()
        val tasks=db.openSteps(pid)
        assertEquals(5,tasks.size)
        assertEquals("确定研究问题",tasks.first().title)
        assertTrue(tasks.all{it.day.dayOfWeek.value<=5})
    }
}
