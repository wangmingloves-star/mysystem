package com.example.mysystem

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StudyDesktopUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun desktopPresetTimerAndArchiveUseTheSameStudyRecord() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val token = "study-ui-${UUID.randomUUID()}"
        val directory = File(app.cacheDir, token).apply { mkdirs() }
        val db = AppDb(object:ContextWrapper(app) {
            override fun getFilesDir() = directory
            override fun getSharedPreferences(name:String,mode:Int) = app.getSharedPreferences("$token-$name",mode)
        })
        try {
            ui.setContent {
                var revision by remember { mutableIntStateOf(0) }
                CompositionLocalProvider(LocalRevision provides revision) {
                    JournalTheme { StudyPage(db) { revision++ } }
                }
            }
            fun tap(label:String) { ui.onNodeWithText(label).performScrollTo().performClick() }
            tap("论文 / 写作")
            ui.onNodeWithText("新建学习计划").assertExists()
            ui.onNodeWithText("论文与写作推进").assertExists()
            ui.onNodeWithText("保存计划").performClick()
            ui.onNodeWithText("09:30   ·   提醒一次").assertExists()
            tap("开始最低行动")
            tap("已完成最低行动")
            ui.onNodeWithText("你已经留下了可以接着写的一笔",substring=true).assertExists()
            tap("开始专注")
            tap("暂停")
            ui.onNodeWithText("继续专注").assertExists()
            val product = "完成图表修订"
            ui.onNodeWithText("做了什么").performScrollTo().performTextInput(product)
            tap("正式保存")
            ui.waitUntil(5000){ui.onAllNodesWithText(product).fetchSemanticsNodes().isNotEmpty()}
            Assert.assertEquals(1,db.list("study_sessions").count{it["record_state"]=="saved"})
            Assert.assertEquals(1,db.list("study_sessions").single{it["record_state"]=="saved"}.studyNumber("minimum_done").toInt())
            ui.onNodeWithText("学习足迹").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText(product).performScrollTo().assertIsDisplayed().performClick()
            tap("查看首次保存的原稿")
            ui.onNodeWithText("首次记录产物："+product,substring=true).assertExists()
            Assert.assertEquals(product,db.list("study_sessions").single{it["record_state"]=="saved"}["product"])
        } finally {
            db.close()
            directory.deleteRecursively()
            app.deleteSharedPreferences("$token-study_preferences")
        }
    }
}