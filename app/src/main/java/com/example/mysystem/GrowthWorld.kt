package com.example.mysystem

import java.time.LocalDate
import java.time.format.DateTimeParseException

internal const val GROWTH_PREF = "growth040."

internal enum class GrowthScene(val key: String, val title: String) {
    Map("map", "山野地图"), Room("room", "我的小屋")
}

internal enum class Place(val key: String, val title: String, val x: Int, val y: Int) {
    Shelf("shelf", "书架", 100, 141),
    Window("window", "窗台", 361, 199),
    Wall("wall", "墙面", 536, 94),
    Desk("desk", "书桌", 511, 249)
}

// Coordinates use the same 640 × 420 artboard as the two illustrations.
internal enum class Keepsake(
    val key: String, val landmark: String, val objectName: String, val place: Place,
    val condition: String, val x: Int, val y: Int
) {
    Start("start", "山间驿站", "小夜灯", Place.Desk, "第一次留下记录", 504, 305),
    Study("study", "引路灯塔", "藏书", Place.Shelf, "第一次保存学习", 89, 175),
    Explore("explore", "松林营地", "旅行罗盘", Place.Desk, "第一次完成冒险", 415, 202),
    Journal("journal", "繁花坡", "花草盆栽", Place.Window, "第一次留下手记", 351, 348),
    Breeze("breeze", "风铃树", "风铃", Place.Wall, "第一次记下心情或精力", 552, 167),
    Reflection("reflection", "暮星", "回忆相册", Place.Shelf, "第一次保存晚间回看", 574, 55),
    Original("original", "发现者旗帜", "旅行明信片", Place.Wall, "第一次完成自己设计的冒险", 290, 184),
    Return("return", "归航热气球", "热气球摆件", Place.Window, "隔了一天或更久再回来", 149, 69),
    Week("week", "七日帆船", "帆船模型", Place.Window, "累计记录 7 天", 157, 338),
    Month("month", "风车岛", "陶瓷风车", Place.Shelf, "累计记录 30 天", 54, 271),
    Season("season", "山顶天文台", "望远镜", Place.Desk, "累计记录 90 天", 256, 94),
    Year("year", "星河", "星图", Place.Wall, "累计记录 365 天", 406, 52)
}

internal data class GrowthDay(
    val date: LocalDate,
    val study: Boolean = false, val adventure: Boolean = false, val journal: Boolean = false,
    val custom: Boolean = false, val mood: String = "", val energy: String = "",
    val reflection: Boolean = false
) {
    val pulse get() = mood.isNotBlank() || energy.isNotBlank()
    val active get() = study || adventure || journal || pulse || reflection
}

internal data class GrowthWorld(
    val days: List<GrowthDay> = emptyList(),
    val unlocks: Map<Keepsake, LocalDate> = emptyMap(),
    val scene: GrowthScene = GrowthScene.Map,
    val layout: Map<Place, String> = emptyMap(),
    val today: GrowthDay? = null
) {
    val studyDays = days.count { it.study }
    val adventureDays = days.count { it.adventure }
    val journalDays = days.count { it.journal }
    val activeDays get() = days.size
    // The path stays lit after the first trip. Its bright marker keeps moving
    // along the same route, including on days between long-term milestones.
    val routeMarker get() = if (activeDays == 0) null else (activeDays - 1) % ROUTE_STEPS

    companion object {
        const val ROUTE_STEPS = 30
    }

    fun at(slot: Place): Keepsake? {
        val choice = layout[slot]
        if (choice == "hidden") return null
        val available = unlocks.keys.filter { it.place == slot }
        return available.find { it.key == choice } ?: available.maxWithOrNull(
            compareBy<Keepsake>({ unlocks[it] }, { it.ordinal })
        )
    }

    fun matchingDays(item: Keepsake): List<LocalDate> = when (item) {
        Keepsake.Study -> days.filter { it.study }
        Keepsake.Explore -> days.filter { it.adventure }
        Keepsake.Journal -> days.filter { it.journal }
        Keepsake.Breeze -> days.filter { it.pulse }
        Keepsake.Reflection -> days.filter { it.reflection }
        Keepsake.Original -> days.filter { it.custom }
        Keepsake.Return -> days.zipWithNext { a, b -> b.takeIf { b.date > a.date.plusDays(1) } }.filterNotNull()
        else -> days
    }.map { it.date }
}

// SQL supplies at most one row per local date. A saved session plus notes on the
// same date can each unlock an object, but still advance the shared route once.
internal fun growthHistory(
    sortedDays: List<GrowthDay>, today: LocalDate, prefs: Map<String, String> = emptyMap()
): GrowthWorld {
    val days = sortedDays.filter { it.active && it.date <= today }
    val discovered = mutableMapOf<Keepsake, LocalDate>()
    for ((index, day) in days.withIndex()) {
        fun found(item: Keepsake) { if (item !in discovered) discovered[item] = day.date }
        if (index == 0) found(Keepsake.Start)
        if (day.study) found(Keepsake.Study)
        if (day.adventure) found(Keepsake.Explore)
        if (day.custom && day.adventure) found(Keepsake.Original)
        if (day.journal) found(Keepsake.Journal)
        if (day.pulse) found(Keepsake.Breeze)
        if (day.reflection) found(Keepsake.Reflection)
        if (index > 0 && day.date > days[index - 1].date.plusDays(1)) found(Keepsake.Return)
        when (index + 1) {
            7 -> found(Keepsake.Week)
            30 -> found(Keepsake.Month)
            90 -> found(Keepsake.Season)
            365 -> found(Keepsake.Year)
        }
    }
    // An earned collectible stays earned when its source is later edited.
    for (item in Keepsake.entries) {
        val previous = prefs[GROWTH_PREF + "earned." + item.key]?.let(::parseGrowthDate) ?: continue
        if (previous <= today && previous < (discovered[item] ?: LocalDate.MAX)) {
            discovered[item] = previous
        }
    }
    return GrowthWorld(
        days, discovered, GrowthScene.entries.find { it.key == prefs[GROWTH_PREF + "scene"] } ?: GrowthScene.Map,
        Place.entries.associateWith { prefs[GROWTH_PREF + it.key].orEmpty() },
        days.lastOrNull()?.takeIf { it.date == today }
    )
}

private fun parseGrowthDate(date: String): LocalDate? = try {
    LocalDate.parse(date)
} catch (_: DateTimeParseException) {
    null // Shared desktop data may include a legacy date that cannot be placed on a calendar.
}

private const val historySql = """
    SELECT day, max(kind='study') AS study, max(kind IN ('quest','custom')) AS adventure,
        max(kind='note') AS journal, max(kind='custom') AS custom, max(mood) AS mood,
        max(energy) AS energy, max(reflection) AS reflection
    FROM (
        SELECT date AS day, 'study' AS kind, '' AS mood, '' AS energy, 0 AS reflection
        FROM study_sessions WHERE deleted_at IS NULL AND record_state='saved'
        UNION ALL SELECT date, CASE WHEN source='user_custom' THEN 'custom' ELSE 'quest' END, '', '', 0
        FROM adventure_logs WHERE deleted_at IS NULL AND status='completed'
        UNION ALL SELECT entry_date, 'note', '', '', 0 FROM notes WHERE deleted_at IS NULL
        UNION ALL SELECT day, 'pulse', mood, energy, trim(reflection)<>''
        FROM trail_days WHERE mood<>'' OR energy<>'' OR trim(reflection)<>''
    ) WHERE day<=? GROUP BY day ORDER BY day
"""

internal fun AppDb.growthWorld(today: LocalDate): GrowthWorld = tx {
    val days = query(historySql, arrayOf(today.toString())).mapNotNull { row ->
        val day = parseGrowthDate(row.studyText("day")) ?: return@mapNotNull null
        GrowthDay(
            day, row.studyFlag("study"), row.studyFlag("adventure"), row.studyFlag("journal"),
            row.studyFlag("custom"), row.studyText("mood"), row.studyText("energy"), row.studyFlag("reflection")
        )
    }
    val prefs = query("SELECT name,value FROM trail_preferences WHERE name LIKE ?", arrayOf("$GROWTH_PREF%"))
        .associate { it.studyText("name") to it.studyText("value") }
    growthHistory(days, today, prefs).also { world ->
        for ((item, date) in world.unlocks) {
            val key = GROWTH_PREF + "earned." + item.key
            if (prefs[key] != date.toString()) setPref(key, date.toString())
        }
    }
}
