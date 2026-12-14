package com.example.mysystem

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class HomeAdventureNavigationTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: AppDb
    private lateinit var directory: File

    @Before fun setup() {
        val tag = "home-adventure-" + UUID.randomUUID()
        directory = File(ui.activity.cacheDir, tag).apply { check(mkdir()) }
        db = AppDb(object : ContextWrapper(ui.activity) {
            override fun getFilesDir() = directory
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("$tag-$name", mode)
        })
    }

    @After fun finish() {
        db.close()
        directory.deleteRecursively()
    }

    @Test fun sceneryAndFootprintsStayOnHomeWhileWorldOpensInAdventure() {
        db.setPref(Appearance.KEY, Appearance(Scenery.Forest, LightMode.Light).encode())
        ui.setContent {
            CompositionLocalProvider(LocalContext provides db.context) { Workspace(db, ui.activity) }
        }

        val shortcut = hasText("冒险地图 · 小屋收藏") and hasClickAction()
        val scenery = hasTestTag("art-forest")
        fun checkHome() {
            ui.waitUntil(10000) {
                ui.onAllNodes(scenery, useUnmergedTree = true).fetchSemanticsNodes().size == 1
            }
            ui.onNodeWithText("Lv.1  觉醒者  ·  0 处足迹").assertIsDisplayed()
            ui.onNodeWithText("山野地图").assertDoesNotExist()
            ui.onNodeWithText("我的小屋").assertDoesNotExist()
            val art = ui.onNode(scenery, useUnmergedTree = true).getUnclippedBoundsInRoot()
            val button = ui.onNode(shortcut).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("首页入口不得遮住风景", button.top >= art.bottom || button.bottom <= art.top)
        }

        checkHome()
        ui.onNodeWithContentDescription("查看累计足迹").performClick()
        ui.onNodeWithText("翻看足迹").assertIsDisplayed()
        ui.onNodeWithText("关闭").performClick()

        ui.onNode(shortcut).performClick()
        ui.waitUntil(10000) {
            ui.onAllNodes(hasText("我的小屋") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("山野地图").assertIsSelected()
        ui.onNodeWithText("我的小屋").performClick()
        ui.onNodeWithContentDescription("布置窗台").assertIsDisplayed()
        ui.onNodeWithContentDescription("关闭成长世界").performClick()
        ui.onNodeWithText("今日邀请").assertIsDisplayed()
        ui.onNode(shortcut).performClick()
        ui.waitUntil(10000) {
            ui.onAllNodesWithContentDescription("布置窗台").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("我的小屋").assertIsSelected()
        ui.onNodeWithContentDescription("关闭成长世界").performClick()
        ui.onNode(hasText("今天") and hasClickAction()).performClick()
        checkHome()
    }
}
