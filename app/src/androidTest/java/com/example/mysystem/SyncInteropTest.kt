package com.example.mysystem

import android.content.Context
import android.content.ContextWrapper
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SyncInteropTest {
    @Test fun canonicalJsonAndInterruptedMedia() {
        assertEquals("""{"a":1.0,"b":0.000001,"c":1e-7,"d":"原文/😀\n"}""",
            syncJson(mapOf("a" to 1.0, "b" to 0.000001, "c" to 0.0000001, "d" to "原文/😀\n")))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "sync-chunks-${UUID.randomUUID()}")
        try {
            val data = "原声片段".toByteArray()
            val hash = MessageDigest.getInstance("SHA-256").digest(data).syncHex()
            val media = SyncMedia(root)
            media.append(hash, 0, data.size.toLong(), data.copyOfRange(0, 2))
            assertEquals(2L, SyncMedia(root).offset(hash))
            assertTrue(runCatching { media.append(hash, 1, data.size.toLong(), byteArrayOf(0)) }.isFailure)
            assertTrue(runCatching { media.append(hash, 2, data.size.toLong(), ByteArray(data.size - 2)) }.isFailure)
            assertEquals(0L, media.offset(hash))
            assertFalse(media.file(hash).exists())
            media.append(hash, 0, data.size.toLong(), data)
            assertArrayEquals(data, media.file(hash).readBytes())
            assertTrue(runCatching { media.file("../outside") }.isFailure)
        } finally { root.deleteRecursively() }
    }

    // Optional live protocol fixture. syncOffer contains the base64-encoded test peer's QR JSON.
    // Use a temporary Windows LanSync instance with synthetic rows and credentials only.
    @Test fun exchangeWithOriginalWindowsPeer() {
        val offer = InstrumentationRegistry.getArguments().getString("syncOffer")
        assumeNotNull(offer)
        val raw = JSONObject(String(Base64.decode(offer, Base64.DEFAULT), Charsets.UTF_8))
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val tag = "interop-${UUID.randomUUID()}"
        val root = File(app.cacheDir, tag).apply { mkdirs() }
        val isolated = object : ContextWrapper(app) {
            override fun getFilesDir(): File = root
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("$tag-$name", mode)
        }
        val db = AppDb(isolated)
        try {
            val client = SyncClient(db, isolated)
            val media = SyncMedia(root)
            val nativeBytes = ByteArray(syncChunk + 107) { (it % 239).toByte() }
            val hash = MessageDigest.getInstance("SHA-256").digest(nativeBytes).syncHex()
            media.append(hash, 0, nativeBytes.size.toLong(), nativeBytes.copyOfRange(0, syncChunk))
            media.append(hash, syncChunk.toLong(), nativeBytes.size.toLong(), nativeBytes.copyOfRange(syncChunk, nativeBytes.size))
            val note = db.insert("notes", mapOf("id" to "interop-phone", "content" to "手机/原文😀", "entry_date" to "2026-12-11"))
            db.insert("media_attachments", mapOf("id" to "interop-audio", "host_type" to "note", "host_id" to note,
                "type" to "audio", "sha256" to hash, "relative_path" to "media/$hash", "byte_size" to nativeBytes.size,
                "edited_transcript" to "校订稿"))
            val photos = List(3) { i ->
                MediaFiles.stage(root, byteArrayOf(37, (i+1).toByte(), 81).inputStream(), "photo") +
                    ("id" to "interop-batch-$i")
            }
            db.attachMedia("note",note,photos)
            val windowsBytes = ByteArray(syncChunk + 233) { (it % 113).toByte() }
            val windowsHash = MessageDigest.getInstance("SHA-256").digest(windowsBytes).syncHex()
            media.append(windowsHash, 0, windowsBytes.size.toLong(), windowsBytes.copyOfRange(0, 43))
            val bad = JSONObject(raw.toString()).put("pin", "0".repeat(64))
            val pinFailure = runCatching { client.pair(bad.toString()) }.exceptionOrNull()
            assertNotNull(pinFailure)
            assertNull(client.saved())
            client.pair(raw.toString())
            assertArrayEquals(windowsBytes, media.file(windowsHash).readBytes())
            assertEquals("电脑/原文😀", db.get("notes", "interop-win")?.get("content"))
            assertEquals("synced", db.get("notes", note)?.get("sync_status"))
            val syncedBatch=db.list("media_attachments").filter { it.studyText("id").startsWith("interop-batch-") }
            assertEquals(photos.map{it["id"]},syncedBatch.map{it["id"]})
            assertTrue(syncedBatch.all { it["sync_status"]=="synced" })
            assertTrue(runCatching { client.pair(raw.toString()) }.isFailure)
            db.update("notes", "interop-win", mapOf("content" to "手机离线稿"))
            val restored = SyncClient(db, isolated)
            restored.synchronize()
            assertNull(db.get("notes", "interop-erase"))
            val conflict = restored.repo.conflicts().single()
            assertEquals("电脑离线稿", JSONObject(conflict.getValue("remote_json") as String).getString("content"))
            val local = requireNotNull(db.get("notes", "interop-win"))
            restored.repo.resolve(conflict, raw.getString("id"), syncDigest("notes", local), false, "人工合并稿")
            restored.synchronize()
            assertTrue(restored.repo.conflicts().isEmpty())
            assertEquals("synced", db.get("notes", "interop-win")?.get("sync_status"))
        } finally {
            db.close()
            root.deleteRecursively()
            app.deleteSharedPreferences("$tag-native_credentials")
        }
    }
}
