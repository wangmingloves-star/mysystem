package com.example.mysystem

import android.database.sqlite.SQLiteDatabase

private const val worldKeys = "name GLOB 'growth040.*' OR name GLOB 'world*'"
private const val linkKeys = "name GLOB 'clue_note/*' OR name GLOB 'adventure_clue/*'"

internal enum class BackupCategory(val label: String, val query: String, val phoneOnly: Boolean = false) {
    Notes("手记", "notes WHERE deleted_at IS NULL"),
    Media("照片与录音", "media_attachments WHERE deleted_at IS NULL"),
    Plans("学习计划", "study_plans WHERE deleted_at IS NULL"),
    Sessions("已保存的学习", "study_sessions WHERE deleted_at IS NULL AND record_state='saved'"),
    Drafts("学习草稿", "study_sessions WHERE deleted_at IS NULL AND record_state='draft'"),
    Feedback("学习反馈", "session_feedbacks WHERE deleted_at IS NULL"),
    Adventures("冒险记录", "adventure_logs WHERE deleted_at IS NULL"),
    Reminders("提醒", "reminders WHERE deleted_at IS NULL"),
    Weeks("周小结", "weekly_reviews WHERE deleted_at IS NULL"),
    Stages("学习阶段", "trail_stages", true),
    Tasks("每日任务", "trail_tasks", true),
    Days("每日状态与回看（天）", "trail_days", true),
    Clues("好奇清单", "trail_curiosity", true),
    Links("手记、线索与冒险关联", "trail_preferences WHERE $linkKeys", true),
    World("世界设置与小屋布置（项）", "trail_preferences WHERE $worldKeys", true),
    History("推荐历史", "trail_seen", true),
    Preferences("其他手机偏好（项）", "trail_preferences WHERE NOT ($linkKeys OR $worldKeys)", true)
}

// One SQLite snapshot for all counts, with identical filtering for both columns.
private val countSql = BackupCategory.entries.joinToString(", ", prefix = "SELECT ") {
    "(SELECT count(*) FROM " + it.query + ")"
}

internal fun backupCounts(database: SQLiteDatabase) = database.rawQuery(countSql, null).use { cursor ->
    check(cursor.moveToFirst())
    BackupCategory.entries.associateWith { cursor.getLong(it.ordinal) }
}

internal data class BackupPreview(
    val phone: Map<BackupCategory, Long>,
    val incoming: Map<BackupCategory, Long>,
    val hasPhoneData: Boolean,
    val fingerprint: String
) {
    val cleared = BackupCategory.entries.filter { phone.getValue(it) > 0 && incoming.getValue(it) == 0L }
    val warning: String = buildList {
        if (!hasPhoneData) add("这份备份不含手机专属资料。恢复后会清空排期、心情与回看、好奇清单、手记关联，并重置世界设置、小屋布置和其他手机偏好。")
        if (cleared.isNotEmpty()) add("本机以下内容将被清空或重置\n" + cleared.joinToString("、") { it.label })
    }.joinToString("\n")
}
