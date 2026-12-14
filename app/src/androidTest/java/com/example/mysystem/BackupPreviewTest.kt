package com.example.mysystem

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.StringWriter
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupPreviewTest {
    private fun isolated(block: (AppDb) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val sandbox = File(app.cacheDir, "preview-" + UUID.randomUUID()).apply { check(mkdir()) }
        try {
            AppDb(object : ContextWrapper(app) {
                override fun getFilesDir() = sandbox
            }).use(block)
        } finally { sandbox.deleteRecursively() }
    }

    private fun AppDb.note(text: String) =
        insert("notes", mapOf("content" to text, "entry_date" to "2026-12-10"))

    private fun BackupArchive.exportText() = StringWriter().also { export(it) }.toString()

    @Test fun oldBackupWarnsWithoutTouchingPhone() = isolated { db ->
        val archive = BackupArchive(db)
        db.note("旧记录")
        val old = JSONObject(archive.exportText()).apply { remove("androidTrailV1") }.toString()
        val id = db.note("本机新增")
        db.setPref("growth040.furniture", "desk")
        db.setPref("adventure_clue/log", "clue")
        db.setPref("clue_note/clue", id)
        db.setPref("journalAppearance", "mountains|system|")
        val preview = archive.preview(old.reader())
        assertFalse(preview.hasPhoneData)
        assertEquals(2L, preview.phone.getValue(BackupCategory.Notes))
        assertEquals(1L, preview.incoming.getValue(BackupCategory.Notes))
        assertEquals(2L, preview.phone.getValue(BackupCategory.Links))
        assertEquals(1L, preview.phone.getValue(BackupCategory.Preferences))
        assertTrue(BackupCategory.World in preview.cleared)
        assertTrue(preview.warning.contains("小屋布置"))
        assertEquals("desk", db.pref("growth040.furniture"))
        assertEquals("本机新增", db.get("notes", id)?.get("content"))

        // The user can make a safety copy without committing the selected restore.
        val safety = archive.exportText()
        assertEquals(2, db.list("notes").size)
        archive.restore(old.reader(), preview)
        assertNull(db.get("notes", id))
        assertEquals("", db.pref("growth040.furniture"))
        archive.restore(safety.reader(), archive.preview(safety.reader()))
        assertEquals("desk", db.pref("growth040.furniture"))
        assertEquals(id, db.pref("clue_note/clue"))
    }

    @Test fun previewRejectsBadReferencesAndStaleSelection() = isolated { db ->
        val archive = BackupArchive(db)
        val id = db.note("原文")
        val data = archive.exportText()
        val preview = archive.preview(data.reader())
        val invalid = JSONObject(data)
        invalid.getJSONObject("androidTrailV1").getJSONArray("trail_stages")
            .put(JSONObject().put("id", "orphan").put("plan_id", "missing").put("name", "测试"))
        assertThrows(Exception::class.java) { archive.preview(invalid.toString().reader()) }
        assertThrows(IllegalArgumentException::class.java) {
            archive.restore(data.replace("原文", "改文").reader(), preview)
        }
        val newer = db.note("预览后的记录")
        assertThrows(IllegalArgumentException::class.java) { archive.restore(data.reader(), preview) }
        assertEquals("原文", db.get("notes", id)?.get("content"))
        assertNotNull(db.get("notes", newer))
    }

    @Test fun previewChecksMediaWithoutPublishingAnyFiles() = isolated { db ->
        val archive = BackupArchive(db)
        val note = db.note("大文件 🌱 {\"media\":{\"test\":\"not base64\"}}")
        val audio = ByteArray(512 * 1024 + 1) { (it % 256).toByte() }
        val first = MediaFiles.stage(db.filesDir, audio.inputStream(), "audio")
        val second = MediaFiles.stage(db.filesDir, byteArrayOf(-1, -1, -1).inputStream(), "photo")
        for (media in listOf(first, second)) {
            db.insert("media_attachments", media + mapOf("host_type" to "note", "host_id" to note))
        }
        val data = archive.exportText().replace("////", "\\/\\/\\/\\/")
        val file = MediaFiles.locate(db.filesDir, first)
        check(file.delete())
        val preview = archive.preview(data.reader())
        assertEquals(2L, preview.incoming.getValue(BackupCategory.Media))
        assertFalse(file.exists())
        val broken = JSONObject(data)
        broken.getJSONObject("media").put(first["sha256"] as String, "AAAA")
        assertThrows(Exception::class.java) { archive.preview(broken.toString().reader()) }
        assertFalse(file.exists())
        archive.restore(data.reader(), preview)
        assertArrayEquals(audio, file.readBytes())
        assertEquals(0, db.filesDir.listFiles()!!.count { it.name.startsWith("restore-") })
    }
}
