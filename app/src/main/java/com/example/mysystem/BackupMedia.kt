package com.example.mysystem

import android.util.Base64
import android.util.Base64InputStream
import android.util.Base64OutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.Reader
import java.io.Writer
import java.security.DigestInputStream
import java.security.MessageDigest
import org.json.JSONTokener

private fun MessageDigest.hexDigest() = digest().joinToString("") { "%02x".format(it) }

/** The enclosing JsonWriter has already opened the media object. Only hex and Base64 go here. */
internal fun writeBackupMedia(root: File, hashes: Set<String>, output: Writer) {
    val ascii = object : OutputStream() {
        override fun write(b: Int) = output.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = output.write(String(b, off, len, Charsets.US_ASCII))
    }
    hashes.forEachIndexed { index, hash ->
        if (index != 0) output.write(",")
        output.write("\"$hash\":\"")
        val sha = MessageDigest.getInstance("SHA-256")
        DigestInputStream(File(root, "media/$hash").inputStream(), sha).use { input ->
            Base64OutputStream(ascii, Base64.NO_WRAP or Base64.NO_CLOSE).use { input.copyTo(it) }
        }
        require(sha.hexDigest() == hash) { "附件校验失败" }
        output.write("\"")
    }
}

/**
 * JsonReader.nextString() materialises an entire recording. Replace each root media value
 * with the digest of its decoded bytes before JsonReader sees it. All other JSON, including
 * nested keys named "media", is left for JsonReader to parse. Preview never writes a file.
 */
internal class BackupMediaReader(input: Reader, private val staging: File? = null) : Reader() {
    private val source = input.buffered()
    private val sha = MessageDigest.getInstance("SHA-256")
    private val fingerprintBytes = ByteArray(8192)
    val sizes = mutableMapOf<String, Long>()
    private var depth = 0
    private var inString = false
    private var escape = false
    private val name = StringBuilder()
    private var media = false
    private var expectingBlob = false
    private var replacement = ""
    private var offset = 0

    // Covers the complete JSON with verified media hashes in place of the Base64 data.
    fun fingerprint() = sha.hexDigest()
    override fun close() = source.close()

    override fun read(chars: CharArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var count = 0
        while (count < minOf(len, fingerprintBytes.size / 2)) {
            val c = nextChar()
            if (c == -1) break
            chars[off + count] = c.toChar()
            fingerprintBytes[count * 2] = (c shr 8).toByte()
            fingerprintBytes[count * 2 + 1] = c.toByte()
            count++
        }
        if (count == 0) return -1
        sha.update(fingerprintBytes, 0, count * 2)
        return count
    }

    private fun nextChar(): Int {
        if (offset < replacement.length) return replacement[offset++].code
        val value = source.read()
        if (value == -1) return -1
        val c = value.toChar()
        if (inString) {
            if (depth == 1 && name.length < 40) name.append(c)
            if (escape) escape = false else if (c == '\\') escape = true else if (c == '"') inString = false
        } else if (expectingBlob) {
            if (c in " \t\r\n") return value
            require(c == '"') { "附件内容无效" }
            replacement = decodeBlob() + "\""
            offset = 0
            expectingBlob = false
        } else when (c) {
            '"' -> {
                inString = true
                if (depth == 1) { name.clear(); name.append(c) }
            }
            '{', '[' -> {
                if (depth == 1) {
                    val key = name.toString()
                    media = c == '{' && (key == "\"media\"" ||
                        ('\\' in key && key.length < 40 && JSONTokener(key).nextValue() == "media"))
                }
                depth++
            }
            '}', ']' -> { depth--; if (depth < 2) media = false }
            ':' -> if (depth == 2 && media) expectingBlob = true
        }
        return value
    }

    private fun decodeBlob(): String {
        val file = staging?.let { File.createTempFile("attachment-", ".part", it) }
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        Base64InputStream(QuotedBase64(source), Base64.DEFAULT).use { bytes ->
            file?.outputStream().use { output ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = bytes.read(buffer)
                    if (n == -1) break
                    digest.update(buffer, 0, n)
                    output?.write(buffer, 0, n)
                    size += n
                }
                output?.fd?.sync()
            }
        }
        val hash = digest.hexDigest()
        require(sizes.put(hash, size) == null) { "附件重复或摘要错误" }
        if (file != null) check(file.renameTo(File(staging, hash))) { "无法暂存附件" }
        return hash
    }
}

/** Read exactly one quoted Base64 value, allowing JSON's escaped slashes and line breaks. */
private class QuotedBase64(private val source: Reader) : InputStream() {
    private var end = false
    override fun read(): Int {
        if (end) return -1
        val raw = source.read()
        if (raw == '"'.code) { end = true; return -1 }
        require(raw >= 32) { "附件内容不完整" }
        val c = if (raw == '\\'.code) when (source.read().toChar()) {
            '/' -> '/'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> {
                var code = 0
                repeat(4) { code = code * 16 + source.read().toChar().digitToInt(16) }
                code.toChar()
            }
            else -> error("附件转义无效")
        } else raw.toChar()
        require(c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "+/= \n\t\r") { "附件编码无效" }
        return c.code
    }
}
