package com.example.mysystem

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.StringWriter
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BackupCompatibilityTest {
    private lateinit var store: AppDb
    private lateinit var sandbox: File

    @Before fun open() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        sandbox = File(context.cacheDir, "backup-test-" + UUID.randomUUID()).apply { check(mkdir()) }
        store = AppDb(object : ContextWrapper(context) {
            override fun getFilesDir(): File = sandbox
        })
    }
    @After fun close() {
        store.close()
        sandbox.deleteRecursively()
    }
    private fun note(text: String) = store.insert("notes", mapOf("content" to text, "entry_date" to "2026-12-10"))

    @Test fun fullBackupPreservesIdentityAndRollsBackOnBrokenData() {
        val device = store.deviceId
        val id = note("测试原文")
        val bytes = byteArrayOf(1, 2, 3, 4)
        val first = MediaFiles.stage(sandbox, bytes.inputStream(), "audio", 125)
        val second = MediaFiles.stage(sandbox, bytes.inputStream(), "audio")
        assertEquals(first["relative_path"], second["relative_path"])
        assertEquals(1, File(sandbox, "media").list()!!.size)
        store.insert("media_attachments", first + mapOf("host_type" to "note", "host_id" to id))
        store.insert("study_sessions", mapOf("date" to "2026-12-10", "record_state" to "draft",
            "timer_status" to "running", "timer_elapsed_ms" to 4500, "timer_running_since_ms" to 2345678))
        val archive = BackupArchive(store)
        val text = StringWriter().also { archive.export(it) }.toString()
        val saved = JSONObject(text)
        assertEquals("my-system-backup", saved.getString("format"))
        assertEquals("AQIDBA==", saved.getJSONObject("media").getString(first["sha256"] as String))
        val newer = note("这条用于验证回滚")
        val corrupted = JSONObject(text)
        corrupted.getJSONObject("media").put(first["sha256"] as String, "BQYH")
        assertTrue(runCatching { archive.restore(corrupted.toString().reader()) }.isFailure)
        assertNotNull(store.get("notes", newer))
        val badForeignKey = JSONObject(text)
        badForeignKey.getJSONObject("tables").getJSONArray("media_attachments").getJSONObject(0).put("host_id", "absent")
        assertTrue(runCatching { archive.restore(badForeignKey.toString().reader()) }.isFailure)
        assertNotNull(store.get("notes", newer))
        saved.getJSONObject("tables").getJSONArray("user_profile_settings").getJSONObject(0).put("device_id", "other")
        MediaFiles.locate(sandbox, first).delete()
        archive.restore(saved.toString().reader())
        assertEquals(device, store.deviceId)
        assertNull(store.get("notes", newer))
        assertEquals("测试原文", store.get("notes", id)!!["content"])
        assertArrayEquals(bytes, MediaFiles.locate(sandbox, first).readBytes())
        assertEquals("paused", store.list("study_sessions").single()["timer_status"])
    }

    @Test fun recoversInterruptedWavAndCameraUri() {
        val wav = File(sandbox, "voice-interrupted.wav")
        val samples = ByteArray(32_000) { (it % 100).toByte() }
        wav.writeBytes(ByteArray(44) + samples)
        assertEquals(1000L, PcmRecording.recover(wav))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(44L, MediaSpeech(context).pcmOffset(wav))
        assertArrayEquals(samples, wav.readBytes().copyOfRange(44, 32_044))
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val photo = File.createTempFile("provider-test-", ".jpg", dir)
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".media", photo)
            context.contentResolver.openOutputStream(uri)!!.use { it.write(byteArrayOf(4, 3, 2, 1)) }
            val row = photo.inputStream().use { MediaFiles.stage(sandbox, it, "photo") }
            assertArrayEquals(byteArrayOf(4, 3, 2, 1), MediaFiles.locate(sandbox, row).readBytes())
        } finally { photo.delete() }
    }

    @Test fun legacyReimportAndConflictsAreIdempotent() {
        val at = "2026-10-02T14:25:00.000Z"
        val current = JSONObject().apply {
            put("date", "2026-10-02"); put("anchor", "洗脸后"); put("minimumAction", "读一句")
            put("startedAt", "2026-10-02T22:00"); put("minimumDone", true); put("actualMinutes", 23.5)
            put("actualMinutesManual", true); put("timerElapsedMs", 1500000); put("product", "当前稿")
            put("blocker", ""); put("nextStep", "查文献"); put("reflection", "原文 🌱")
        }
        val record = JSONObject().apply {
            put("id", "old-id"); put("createdAt", at); put("updatedAt", at); put("current", current)
            put("original", JSONObject(current.toString()).put("product", "第一版"))
            put("feedback", JSONArray().put(JSONObject().put("id", "feedback-id").put("text", "再读一次").put("createdAt", at)))
        }
        val draft = JSONObject(current.toString()).apply {
            put("id", "draft"); put("timer", JSONObject().put("status", "running").put("elapsedMs", 222).put("runningSince", 333))
            put("touched", true); put("pendingFeedback", "继续")
        }
        val data = JSONObject().apply {
            put("format", "microhabit-demo"); put("version", 1)
            put("settings", JSONObject().put("anchor", "a").put("minimumAction", "b").put("recognition", "c"))
            put("records", JSONArray().put(record)); put("draft", draft)
        }
        val root = JSONObject().put("format", "microhabit-demo-backup").put("version", 1).put("exportedAt", at).put("data", data)
        val importer = LegacyBackup(store)
        assertEquals(1, importer.importText(root.toString()))
        assertEquals(0, importer.importText(root.toString()))
        assertEquals("paused", store.get("study_sessions", "draft")!!["timer_status"])
        assertEquals(0, store.list("sync_conflicts").size)
        current.put("reflection", "新复盘")
        assertEquals(0, importer.importText(root.toString()))
        assertEquals(0, importer.importText(root.toString()))
        assertEquals(1, store.list("sync_conflicts").size)
        assertEquals("原文 🌱", store.get("study_sessions", "old-id")!!["reflection"])
        data.getJSONObject("settings").put("anchor", "不应写入")
        draft.put("id", "feedback-id")
        assertTrue(runCatching { importer.importText(root.toString()) }.isFailure)
        assertEquals("a", store.list("user_profile_settings").single()["default_anchor"])
    }
}
