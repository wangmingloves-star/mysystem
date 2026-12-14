package com.example.mysystem

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class StudyMigrationTest {
    private fun isolated(test: (AppDb) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(app.cacheDir, "study-test-" + UUID.randomUUID())
        check(root.mkdir())
        val context = object : ContextWrapper(app) { override fun getFilesDir() = root }
        try { AppDb(context).use(test) } finally { root.deleteRecursively() }
    }

    @Test fun recoverDraftFreezeOriginalAndAppendFeedback() = isolated { db ->
        val store = StudyStore(db)
        val id = store.draft(null).studyText("id")
        store.edit(id, mapOf("product" to "首稿", "minimum_done" to 1, "blocker" to "缺资料", "next_step" to "查目录"))
        store.timer(id, "focus", 1000L)
        assertEquals(120000L, studyElapsed(store.draft(null), 121000L))
        store.timer(id, "pause", 121000L)
        assertEquals(120000L, studyElapsed(store.draft(null), 999999L))
        store.save(id, emptyMap(), "")
        val first = db.get("study_sessions", id)!!
        assertEquals(2.0, first.studyNumber("actual_minutes").toDouble(), 0.0001)
        assertEquals("首稿", JSONObject(first.studyText("original_snapshot_json")).getString("product"))
        store.save(id, mapOf("product" to "修订"), "15", true)
        assertEquals(first["original_snapshot_json"], db.get("study_sessions", id)!!["original_snapshot_json"])
        store.append(id, "反馈一", "manual_paste")
        store.append(id, "反馈二", "deepseek_ai")
        val feedback = db.query("SELECT content FROM session_feedbacks ORDER BY position")
        assertEquals(listOf("反馈一","反馈二"), feedback.map { it["content"] })
        assertNotEquals(id, store.draft(null).studyText("id"))
    }

    @Test fun dailyRulesSkipStartedDayAndKeepTomorrow() = isolated { db ->
        val now = ZonedDateTime.parse("2026-12-11T08:00:00+08:00[Asia/Shanghai]")
        val id = db.insert("study_plans", mapOf("name" to "测试", "daily_target_minutes" to 30, "prompt_time" to "09:30", "strict_mode" to 1))
        val first = studyAlarmRules(db, now)
        val times = listOf(9 to 30, 9 to 45, 21 to 30)
        times.forEachIndexed { i, (h,m) ->
            assertEquals(now.withHour(h).withMinute(m).toInstant().toEpochMilli(), first["study/" + id + "/" + (i+1)]?.get("at"))
        }
        val store = StudyStore(db)
        val draft = store.draft(id, now.toLocalDate())
        store.timer(draft.studyText("id"), "minimum")
        val tomorrow = studyAlarmRules(db, now)
        assertEquals(now.plusDays(1).withHour(9).withMinute(30).toInstant().toEpochMilli(), tomorrow["study/" + id + "/1"]?.get("at"))
        db.update("study_plans", id, mapOf("strict_mode" to 0))
        assertTrue(studyAlarmRules(db, now).isEmpty())
    }

    @Test fun streakRequiresSameRecordAndAiRequiresExactlyThreeValidCards() = isolated { db ->
        val date = LocalDate.parse("2026-12-11")
        val full = mapOf("date" to date.minusDays(2).toString(), "actual_minutes" to 30)
        val ember = mapOf("date" to date.minusDays(1).toString(), "minimum_done" to 1, "blocker" to "阻塞", "next_step" to "下一步")
        assertEquals(1, studyStreak(listOf(full, ember), 30, date))
        assertEquals(StudyGoal.Missed, studyGoal(listOf(ember - "blocker", ember - "next_step"), 30))
        val ai = AiClient(db)
        val card = JSONObject().put("title","雨声").put("description","听一分钟").toString()
        assertEquals(3, ai.parseCards("[" + listOf(card,card,card).joinToString() + "]").size)
        assertTrue(runCatching { ai.parseCards("[" + card + "]") }.isFailure)
        val bad = JSONObject(card).put("description", 5).toString()
        assertTrue(runCatching { ai.parseCards("[" + listOf(card,card,bad).joinToString() + "]") }.isFailure)
        assertTrue(runCatching { AiClient.endpoint("https://u@bad.example","test") }.isFailure)
        assertTrue(runCatching { AiClient.endpoint("http://bad.example","test") }.isFailure)
    }

    @Test fun encryptedCredentialRoundTrip() = isolated { db ->
        val key = "test-" + UUID.randomUUID()
        val storage = NativeSecrets(db.context)
        try {
            storage.write(key, "仅测试")
            assertEquals("仅测试", NativeSecrets(db.context).read(key))
            storage.write(key, null)
            assertNull(storage.read(key))
        } finally { storage.write(key, null) }
    }
}
