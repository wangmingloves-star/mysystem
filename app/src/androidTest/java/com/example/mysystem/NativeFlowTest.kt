package com.example.mysystem

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.util.UUID
import org.junit.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var store: AppDb
    private lateinit var folder: File

    @Before fun openDatabase() {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        folder=File(app.cacheDir,"flow-"+UUID.randomUUID()).apply{mkdirs()}
        store=AppDb(object:ContextWrapper(app){override fun getFilesDir():File=folder})
    }
    @After fun closeDatabase() {store.close();folder.deleteRecursively()}

    @Test fun writeNoteAndAppointmentFromHome() {
        compose.setContent {
            var revision by remember{mutableIntStateOf(0)}
            CompositionLocalProvider(LocalRevision provides revision) {
                MaterialTheme { JournalHome(store,{revision++},{},{}) }
            }
        }
        compose.onNodeWithTag("journal-input").performScrollTo().performTextInput("明天晚上8点半复习语文")
        compose.onNodeWithText("保存").performScrollTo().performClick()
        compose.waitForIdle()
        Assert.assertEquals("明天晚上8点半复习语文",store.list("notes").single()["content"])
        Assert.assertEquals(store.list("notes").single()["id"],store.list("reminders").single()["note_id"])
        compose.onNodeWithText("今日轨迹",substring=true).performScrollTo().assertIsDisplayed()
    }

    @Test fun moodOnlyDayIsNotBlank() {
        store.setDay(LocalDate.now(),"energy","想休息")
        compose.setContent {
            JournalTheme { JournalHome(store,{},{},{}) }
        }
        compose.onNodeWithText("已记下今天的状态。").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("今天这一页还是崭新的空白纸。").assertDoesNotExist()
    }

    @Test fun createStampAndReadCustomAdventure() {
        compose.setContent {
            var revision by remember{mutableIntStateOf(0)}
            CompositionLocalProvider(LocalRevision provides revision) {
                JournalTheme { AdventurePage(store, changed = {revision++}) }
            }
        }
        compose.onNodeWithText("自创冒险").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("看看今天的云")
        compose.onNodeWithText("接下冒险").performClick()
        compose.onNodeWithText("盖章留痕").performScrollTo().performClick()
        compose.onNodeWithText("有什么出乎你的意料？").performTextInput("记住了一片蓝天")
        compose.onNodeWithText("盖章").performClick()
        compose.onNodeWithText("图鉴 (1)").performClick()
        compose.onNodeWithText("留痕：记住了一片蓝天").performScrollTo().assertIsDisplayed()
        val footprints=store.query("SELECT * FROM ($timelineSql) WHERE day=?",arrayOf(LocalDate.now().toString()))
        Assert.assertEquals("冒险盖章",footprints.single()["kind"])
        Assert.assertEquals(88,store.list("adventure_templates").size)
    }
}
