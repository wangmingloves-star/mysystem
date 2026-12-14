package com.example.mysystem

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import javax.net.ssl.HttpsURLConnection

data class AiCard(val title: String, val description: String)
enum class AiFailure { missingKey, network, timeout, invalidConfig, response }
class AiException(message: String, val reason: AiFailure = AiFailure.response) : Exception(message)

class AiClient(private val db: AppDb) {
    suspend fun adventures(
        energyState: String, availableTime: String, scene: String, moodNote: String,
        recentNoteSnippets: List<String>
    ): List<AiCard> = request(
        "提供恰好三条可选的小冒险。只输出 JSON 数组，每项仅含非空字符串 title 和 description。",
        JSONObject().put("energyState", energyState).put("availableTime", availableTime)
            .put("scene", scene).put("moodNote", moodNote).put("recentNoteSnippets", JSONArray(recentNoteSnippets)),
        ::parseCards
    )

    suspend fun outline(goal:String, content:String, minutes:Int, deadline:String):String = request(
        "为用户拆解学习计划。只输出 3 至 20 行中文，每行格式为阶段名｜一个可验收的具体动作。每行不超过给定的单次分钟数。不要编号、解释或添加 Markdown。",
        JSONObject().put("goal",goal).put("outline",content).put("minutes",minutes).put("deadline",deadline)
    ) { raw ->
        val lines=raw.lines().filter { it.isNotBlank() }
        if(lines.size !in 3..20 || lines.any { it.length>180 || it.split('｜').let { p -> p.size!=2 || p.any(String::isBlank) } })
            throw AiException("生成的步骤不完整，原来的草稿已保留")
        lines.joinToString("\n")
    }

    suspend fun feedback(session: Row): String {
        if (session["record_state"] != "saved") throw AiException("请先正式保存学习记录")
        val input = JSONObject().put("actualMinutes", session["actual_minutes"] ?: JSONObject.NULL)
            .put("minimumDone", (session["minimum_done"] as? Number)?.toInt() == 1)
            .put("product", session["product"]).put("blocker", session["blocker"])
            .put("nextStep", session["next_step"]).put("reflection", session["reflection"])
        return request("根据本人的学习记录提供简短、客观的下一步建议。不要推断未填写的产物。", input) { it }
    }

    internal fun parseCards(reply: String): List<AiCard> {
        val cards = JSONArray(reply)
        if (cards.length() != 3) throw AiException("AI 响应需要三张卡片")
        return List(3) { i ->
            val card = cards.getJSONObject(i)
            val title = card.opt("title") as? String
            val description = card.opt("description") as? String
            if (card.length() != 2 || title.isNullOrBlank() || description.isNullOrBlank())
                throw AiException("AI 返回的冒险卡格式无效")
            AiCard(title, description)
        }
    }

    private suspend fun <T> request(instruction: String, input: JSONObject, parse: (String) -> T): T =
        withContext(Dispatchers.IO) {
            val secret = try { NativeSecrets(db.context).read("deepseek_api_key")?.trim() }
                catch (_: Exception) { throw AiException("无法读取本机密钥，请重新设置 API Key", AiFailure.network) }
            if (secret.isNullOrEmpty()) throw AiException("请设置 DeepSeek API Key", AiFailure.missingKey)
            val profile = db.list("user_profile_settings").first()
            val uri = endpoint(profile["base_url"].toString(), profile["model"].toString())
            val conn = uri.toURL().openConnection() as HttpsURLConnection
            try {
                conn.connectTimeout = 25_000
                conn.readTimeout = 25_000
                conn.instanceFollowRedirects = false
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Authorization", "Bearer " + secret)
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val messages = JSONArray()
                    .put(JSONObject().put("role", "system").put("content", instruction))
                    .put(JSONObject().put("role", "user").put("content", input.toString()))
                val body = JSONObject().put("model", profile["model"]).put("messages", messages)
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val status = conn.responseCode
                if (status != 200) throw AiException("AI 服务返回 HTTP " + status)
                val reply = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val content = JSONObject(reply).getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").opt("content") as? String
                if (content.isNullOrBlank()) throw AiException("AI 服务返回空内容")
                parse(content.trim())
            } catch (_: SocketTimeoutException) { throw AiException("AI 请求超时", AiFailure.timeout) }
            catch (_: IOException) { throw AiException("无法连接 AI 服务", AiFailure.network) }
            catch (_: JSONException) { throw AiException("AI 响应格式无效") }
            finally { conn.disconnect() }
        }

    companion object {
        internal fun endpoint(base: String, model: String): URI {
            val uri = try { URI(base.trim().trimEnd('/') + "/chat/completions") }
                catch (_: Exception) { throw AiException("接口地址无效", AiFailure.invalidConfig) }
            if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null ||
                uri.query != null || uri.fragment != null || model.isBlank())
                throw AiException("请填写模型名和有效的 HTTPS 接口地址", AiFailure.invalidConfig)
            return uri
        }
    }
}