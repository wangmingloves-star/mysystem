package com.example.mysystem

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.lang.ref.WeakReference
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

private const val maxBody = 32 * 1024 * 1024
internal const val syncChunk = 256 * 1024

internal data class SyncLink(val host: String, val port: Int, val pin: String, val id: String, val token: String) {
    fun json(): String = syncJson(mapOf("v" to 1, "host" to host, "port" to port, "pin" to pin, "id" to id, "token" to token))

    companion object {
        fun parse(value: JSONObject, deviceId: String, tokenField: String): SyncLink {
            val host = value.getString("host")
            val octets = host.split('.').map { it.toIntOrNull() }
            require(octets.size == 4 && octets.all { it != null && it in 0..255 } &&
                octets.joinToString(".") == host && (octets[0] == 10 || octets[0] == 192 && octets[1] == 168 ||
                    octets[0] == 172 && (octets[1] ?: -1) in 16..31)) { "配对地址应为局域网 IPv4 地址" }
            val id = value.getString("id")
            val pin = value.getString("pin")
            val port = value.getInt("port")
            val token = value.getString(tokenField)
            require(value.getInt("v") == 1 && id.isNotBlank() && id != deviceId && port in 1..65535 &&
                syncHashPattern.matches(pin) && token.matches(Regex("[A-Za-z0-9_-]{43}="))) { "无效的电脑配对码" }
            return SyncLink(host, port, pin, id, token)
        }
    }
}

private class PinnedTransport(private val link: SyncLink) {
    private val trust = object : X509TrustManager {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val leaf = chain.firstOrNull() ?: throw CertificateException("电脑未出示证书")
            if (MessageDigest.getInstance("SHA-256").digest(leaf.encoded).syncHex() != link.pin)
                throw CertificateException("电脑证书与配对码不符")
        }
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String): Unit = throw CertificateException()
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }
    private val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trust), null) }

    fun post(route: String, payload: Row = emptyMap()): JSONObject {
        val bytes = syncJson(payload).toByteArray()
        require(bytes.size <= maxBody) { "单次同步数据超出上限" }
        val url = URL("https", link.host, link.port, "/$route")
        val connection = url.openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        try {
            connection.sslSocketFactory = ssl.socketFactory
            // The self-signed Windows certificate identifies the peer by its QR fingerprint, not DNS.
            connection.setHostnameVerifier { host, session ->
                host == link.host && session.peerCertificates.firstOrNull()?.let {
                    MessageDigest.getInstance("SHA-256").digest(it.encoded).syncHex() == link.pin
                } == true
            }
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8000
            connection.readTimeout = 30000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (route != "pair") connection.setRequestProperty("Authorization", "Bearer ${link.token}")
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            check(connection.responseCode == 200) { "局域网请求失败（${connection.responseCode}）" }
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            connection.inputStream.use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(n <= maxBody - result.size()) { "单次同步数据超出上限" }
                    result.write(buffer, 0, n)
                }
            }
            return JSONObject(result.toString("UTF-8"))
        } finally {
            connection.disconnect()
        }
    }
}

internal class SyncMedia(root: File) {
    private val dir = File(root, "media")
    fun file(hash: String, partial: Boolean = false): File {
        require(syncHashPattern.matches(hash)) { "无效附件摘要" }
        return File(dir, if (partial) ".$hash.sync-part" else hash)
    }
    fun offset(hash: String): Long = if (file(hash).isFile) -1 else file(hash, true).length()
    fun read(hash: String, at: Long, total: Long): ByteArray = RandomAccessFile(file(hash), "r").use { input ->
        check(input.length() == total && at in 0..total) { "源附件大小或续传位置无效" }
        input.seek(at)
        ByteArray(minOf(syncChunk.toLong(), total - at).toInt()).also { input.readFully(it) }
    }
    fun append(hash: String, at: Long, total: Long, bytes: ByteArray) {
        require(at in 0..total && bytes.size <= syncChunk && bytes.size <= total - at &&
            (bytes.isNotEmpty() || at == total)) { "附件分块无效" }
        if (file(hash).exists()) return
        check(dir.isDirectory || dir.mkdirs())
        val part = file(hash, true)
        RandomAccessFile(part, "rw").use {
            check(it.length() == at) { "附件续传位置已变化" }
            it.seek(at)
            it.write(bytes)
        }
        if (bytes.size.toLong() == total - at) {
            val digest = MessageDigest.getInstance("SHA-256")
            part.inputStream().buffered().use { input ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    digest.update(buf, 0, n)
                }
            }
            if (digest.digest().syncHex() != hash) {
                part.delete()
                error("附件摘要校验失败")
            }
            check(part.renameTo(file(hash))) { "无法发布完整附件" }
        }
    }
}

internal class SyncClient(val db: AppDb, context: Context) {
    val status = kotlinx.coroutines.flow.MutableStateFlow("尚未配对")
    val uiRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val repo = SyncRepository(db)
    private val media = SyncMedia(db.filesDir)
    private val secrets = NativeSecrets(context.applicationContext)
    private var link: SyncLink? = null
    private var loaded = false
    @Synchronized fun saved(): SyncLink? {
        if (!loaded) {
            val stored = secrets.read("lan_sync_peer")
            link = stored?.let { SyncLink.parse(JSONObject(it), db.deviceId, "token") }
            link?.let { repo.bind(it.id) }
            if (link != null) status.value = "已配对 · 等待同步"
            loaded = true
        }
        return link
    }

    @Synchronized fun pair(payload: String) {
        require(payload.length in 1..8192)
        val offer = SyncLink.parse(JSONObject(payload), db.deviceId, "code")
        val current = saved()
        check(current == null || current.id == offer.id) { "已有配对电脑" }
        val response = PinnedTransport(offer).post("pair", mapOf("id" to db.deviceId, "code" to offer.token))
        val connected = offer.copy(token = response.getString("token"))
        SyncLink.parse(JSONObject(connected.json()), db.deviceId, "token")
        secrets.write("lan_sync_peer", connected.json())
        link = connected
        repo.bind(connected.id)
        synchronize()
    }

    @Synchronized fun synchronize(): Boolean {
        val peer = saved() ?: return false
        val transport = PinnedTransport(peer)
        val before = db.tx { repo.snapshot() }
        val remote = transport.post("manifest").getJSONObject("hashes").stringMap()
        val outgoing = before.patches(remote, repo.bases(peer.id))
        for (patch in outgoing) {
            if (patch["table"] != "media_attachments") continue
            @Suppress("UNCHECKED_CAST") val row = patch.getValue("row") as Row
            if (row["deleted_at"] != null) continue
            validateMedia(row)
            val hash = row["sha256"] as String
            val total = (row["byte_size"] as Number).toLong()
            var at = transport.post("offset", mapOf("hash" to hash)).getLong("offset")
            if (at == -1L) continue
            do {
                val bytes = media.read(hash, at, total)
                transport.post("upload", mapOf("hash" to hash, "at" to at, "total" to total,
                    "bytes" to Base64.encodeToString(bytes, Base64.NO_WRAP)))
                at += bytes.size
            } while (at < total)
        }
        val exchange = transport.post("exchange", mapOf("hashes" to before.hashes, "patches" to outgoing))
        val incoming = exchange.getJSONArray("patches")
        for (i in 0 until incoming.length()) {
            val patch = incoming.getJSONObject(i)
            val row = patch.getJSONObject("row").syncMap()
            if (patch.getString("table") != "media_attachments" || row["deleted_at"] != null) continue
            validateMedia(row)
            val hash = row["sha256"] as String
            val total = (row["byte_size"] as Number).toLong()
            var at = media.offset(hash)
            if (at == -1L) continue
            require(at <= total) { "附件续传位置超出范围" }
            do {
                val encoded = transport.post("download", mapOf("hash" to hash, "at" to at)).getString("bytes")
                require(encoded.length <= (syncChunk + 2) / 3 * 4)
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                media.append(hash, at, total, bytes)
                at += bytes.size
            } while (at < total)
        }
        val after = db.tx { repo.apply(incoming); repo.snapshot() }
        val hashes = exchange.getJSONObject("hashes").stringMap()
        val common = after.hashes.filter { (key, value) -> hashes[key] == value }
        transport.post("ack", mapOf("common" to common))
        repo.acknowledge(peer.id, common)
        val changed = incoming.length() != 0 || outgoing.isNotEmpty() || common.keys.any { after.rows[it]?.get("sync_status") != "synced" }
        if (changed) uiRevision.value++
        status.value = "已同步 · " + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"))
        return changed
    }

    companion object {
        private var instance = WeakReference<SyncClient>(null)
        @Synchronized fun forDb(db: AppDb, context: Context): SyncClient {
            return instance.get()?.takeIf { it.db === db } ?: SyncClient(db, context).also { instance = WeakReference(it) }
        }
    }
}
