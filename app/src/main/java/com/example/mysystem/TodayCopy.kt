package com.example.mysystem

internal data class ChapterRank(val level: Int, val name: String, val start: Int, val end: Int)

private val chapterRanks = listOf(
    ChapterRank(1, "觉醒者", 0, 5),
    ChapterRank(2, "观察家", 5, 15),
    ChapterRank(3, "破冰者", 15, 35),
    ChapterRank(4, "探索者", 35, 65),
    ChapterRank(5, "执笔者", 65, 110),
    ChapterRank(6, "人生主角", 110, 200),
)

internal fun chapterRank(count: Int) = chapterRanks.firstOrNull { count < it.end } ?: chapterRanks.last()

