package com.example.mysystem

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.StringWriter
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CountDownLatch
import org.junit.*
import org.junit.Assert.*

class PhotoBatchTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(app.cacheDir,"captures/photos-"+UUID.randomUUID()).apply { check(mkdirs()) }
    private val db = AppDb(object:ContextWrapper(app) { override fun getFilesDir() = folder })
    private val day = LocalDate.now()
    private fun photo(index:Int): File = File(folder,"image-$index.png").apply {
        val bitmap = Bitmap.createBitmap(20,20,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff136070.toInt()+index*0x070503)
        outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        bitmap.recycle()
    }
    @After fun close() { db.close();folder.deleteRecursively() }

    @Test fun cancelledAppendPartialFailureAndRestoreOrder() {
        val drafts = MediaDrafts()
        val draft = drafts.obtain("batch")
        val gate = CountDownLatch(1)
        val files = List(20,::photo)
        compose.runOnIdle {
            draft.stageBatch(1) { gate.await(); files[0].inputStream().use { MediaFiles.stage(folder,it,"photo") } }
            assertTrue(draft.busy)
            assertSame(draft, drafts.obtain("batch", draft.encoded))
            gate.countDown()
        }
        compose.waitUntil(10000) { !draft.busy }
        val initial=draft.encoded
        compose.runOnIdle { draft.stageBatch(0) { error("cancelled") } }
        assertEquals(initial,draft.encoded)
        compose.runOnIdle {
            draft.stageBatch(21) { i ->
                if(i==20) error("测试读取失败")
                files[i].inputStream().use { MediaFiles.stage(folder,it,"photo") }
            }
        }
        compose.waitUntil(15000) { !draft.busy }
        assertEquals(1,draft.duplicates)
        assertTrue(draft.error.contains("测试读取失败"))
        assertEquals(21,draft.completed)
        val expected = files.map{MediaFiles.digest(it.readBytes())}
        assertEquals(expected,MediaDraft(draft.encoded).attachments.map{it["sha256"]})
        db.saveNote("",day,null,draft.attachments)
        val archive = BackupArchive(db)
        val text=StringWriter().also{archive.export(it)}.toString()
        archive.restore(text.reader())
        assertEquals(expected,db.list("media_attachments").map{it["sha256"]})
        drafts.forget("batch")
    }

    @Test fun pickerAppendRemoveSaveAndSwipe() {
        val uris = List(20) { FileProvider.getUriForFile(app,app.packageName+".media",photo(it)) }
        var next = uris.take(1)
        val owner = object:ActivityResultRegistryOwner {
            override val activityResultRegistry=object:ActivityResultRegistry() {
                override fun <I,O> onLaunch(requestCode:Int, contract:ActivityResultContract<I,O>, input:I, options:ActivityOptionsCompat?) {
                    assertTrue(contract is ActivityResultContracts.PickMultipleVisualMedia)
                    dispatchResult(requestCode,next)
                }
            }
        }
        compose.setContent {
            var rev by remember { mutableIntStateOf(0) }
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner,LocalRevision provides rev) {
                JournalTheme { PageColumn {
                    NoteEditor(db,day){ rev++ }
                    if(rev>0) MediaViewer(db,"note",db.list("notes").single()["id"] as String)
                } }
            }
        }
        fun pick(batch:List<Uri>, count:Int) {
            next=batch
            compose.onNodeWithContentDescription("附照片").performScrollTo().performClick()
            compose.onNodeWithText("从相册选择（可多选）").performClick()
            compose.waitUntil(12000) { compose.onAllNodesWithText("$count 张照片",substring=true).fetchSemanticsNodes().isNotEmpty() }
        }
        pick(uris.take(1),1)
        pick(emptyList(),1)
        compose.onNodeWithContentDescription("移除照片 1").performClick()
        pick(uris.take(9),9)
        pick(uris,20)
        compose.onNodeWithText("保存").performScrollTo().performClick()
        compose.onNodeWithText("+11").performScrollTo().performClick()
        compose.onNodeWithText("9 / 20").assertIsDisplayed()
        compose.onNodeWithTag("photo-pager").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("10 / 20").assertIsDisplayed()
        compose.onNodeWithText("关闭预览").performClick()
        assertEquals(20,db.list("media_attachments").size)
    }

    @Test fun pinchLocksPagingUntilZoomIsReset() {
        val pictures=List(2){photo(it).inputStream().use { stream->MediaFiles.stage(folder,stream,"photo") }}
        val id=db.saveNote("",day,null,pictures)
        compose.setContent { JournalTheme { MediaViewer(db,"note",id) } }
        compose.onNodeWithTag("photo-1").performClick()
        val gallery=compose.onNodeWithTag("photo-pager")
        fun scale(start:Float,end:Float) {
            gallery.performTouchInput {
                fun location(sign:Int, radius:Float) = Offset(center.x+sign*width*radius,center.y)
                down(0,location(-1,start))
                down(1,location(1,start))
                for (step in 1..12) {
                    val radius=start+(end-start)*step/12
                    updatePointerTo(0,location(-1,radius))
                    updatePointerTo(1,location(1,radius))
                    move(24)
                }
                up(0)
                up(1)
            }
            compose.waitForIdle()
        }
        scale(.10f,.38f)
        gallery.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("1 / 2").assertIsDisplayed()
        scale(.41f,.04f)
        gallery.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("2 / 2").assertIsDisplayed()
    }

    @Test fun stampRetainsOriginals() {
        val service=Adventures(db)
        service.custom(day.toString(),null,"一起散步",false)
        val id=service.current(day.toString())!!["id"] as String
        val rows = List(9){photo(it).inputStream().use{stream->MediaFiles.stage(folder,stream,"photo")}}
        service.complete(id,"风吹过树叶",rows)
        val saved = db.list("media_attachments")
        assertEquals(rows.map{it["sha256"]},saved.map{it["sha256"]})
        assertTrue(saved.all{it["host_id"]==id && it["host_type"]=="adventure_log"})
    }
}
