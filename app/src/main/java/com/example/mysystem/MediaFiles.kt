package com.example.mysystem

import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeFormatterBuilder
import android.system.Os


internal object MediaFiles {
    private val digestPattern = Regex("[0-9a-f]{64}")

    fun locate(root: File, row: Row): File {
        val hash = row["sha256"] as? String
        require(hash != null && digestPattern.matches(hash) && row["relative_path"] == "media/$hash") { "附件路径无效" }
        return File(File(root, "media"), hash)
    }

    fun digest(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    fun stage(root: File, input: InputStream, type: String, duration: Long? = null): Row {
        require(type == "photo" || type == "audio")
        val dir = File(root, "media").apply { mkdirs() }
        val temp = File.createTempFile("stage-", ".part", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val size = temp.outputStream().use { DigestInputStream(input, digest).copyTo(it) }
            require(size > 0) { "附件为空" }
            val hash = hex(digest.digest())
            // Same-volume rename makes the complete, verified blob visible in one operation.
            publish(temp, File(dir, hash))
            return mapOf("type" to type, "sha256" to hash, "relative_path" to "media/$hash",
                "byte_size" to size, "duration_ms" to duration)
        } finally {
            temp.delete()
        }
    }

    fun publish(temp: File, destination: File) {
        destination.parentFile!!.mkdirs()
        Os.rename(temp.absolutePath, destination.absolutePath)
    }
}

// The existing clients sort by created_at, id. A fixed precision avoids random UUID
// ordering when the device clock returns the same value for several insertions.
private val attachmentTimestamp = DateTimeFormatterBuilder().appendInstant(6).toFormatter()

internal fun AppDb.attachMedia(host: String, id: String, rows: List<Row>) {
    val start = Instant.now()
    rows.forEachIndexed { i, row ->
        val time = attachmentTimestamp.format(start.plusNanos(i * 1000L))
        insert("media_attachments", row + mapOf("host_type" to host, "host_id" to id,
            "created_at" to time, "updated_at" to time))
    }
}
