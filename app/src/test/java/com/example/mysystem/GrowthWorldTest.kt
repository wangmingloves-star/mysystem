package com.example.mysystem

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class GrowthWorldTest {
    private val day = LocalDate.of(2026, 2, 20)

    @Test fun sixKindsAdvanceTheJourneyEvenOnTheirOwn() {
        val cases = listOf(
            GrowthDay(day,study=true) to Keepsake.Study,
            GrowthDay(day,adventure=true) to Keepsake.Explore,
            GrowthDay(day,journal=true) to Keepsake.Journal,
            GrowthDay(day,mood="平静") to Keepsake.Breeze,
            GrowthDay(day,energy="想休息") to Keepsake.Breeze,
            GrowthDay(day,reflection=true) to Keepsake.Reflection
        )
        for ((entry, item) in cases) {
            val world = growthHistory(listOf(entry),day)
            assertEquals(1,world.activeDays)
            assertEquals(setOf(Keepsake.Start,item),world.unlocks.keys)
            assertEquals(listOf(day),world.matchingDays(item))
        }
        val empty = growthHistory(listOf(GrowthDay(day),GrowthDay(day.plusDays(1),study=true)),day)
        assertTrue(empty.unlocks.isEmpty())
        assertEquals(0,empty.activeDays)
        assertNull(empty.routeMarker)
    }

    @Test fun routeMarkerContinuesAfterThirtyDaysAndWaitsOnDaysOff() {
        val entries = (0L..30L).map { GrowthDay(day.plusDays(it),energy="还不错") }
        val firstTrip = growthHistory(entries,day.plusDays(29))
        assertEquals(29,firstTrip.routeMarker)
        val anotherDay = growthHistory(entries,day.plusDays(30))
        assertEquals(0,anotherDay.routeMarker)
        assertEquals(31,anotherDay.activeDays)
        assertEquals(anotherDay.routeMarker,growthHistory(entries,day.plusDays(45)).routeMarker)
        assertTrue(anotherDay.unlocks.keys.containsAll(firstTrip.unlocks.keys))
    }

    @Test fun restNeverPenalizesAndReturningAddsACollectible() {
        val before = listOf(GrowthDay(day,study=true,journal=true))
        val away = day.plusDays(67)
        val rested = growthHistory(before,away)
        assertEquals(1,rested.activeDays)
        assertNull(rested.today)
        assertFalse(Keepsake.Return in rested.unlocks)
        val after = before + GrowthDay(away,adventure=true,custom=true)
        val returned = growthHistory(after,away)
        assertEquals(2,returned.activeDays)
        assertTrue(returned.unlocks.keys.containsAll(rested.unlocks.keys))
        assertEquals(away,returned.unlocks[Keepsake.Return])
        assertEquals(away,returned.unlocks[Keepsake.Original])
        assertEquals(listOf(away),returned.matchingDays(Keepsake.Return))
        assertEquals(listOf(day),returned.matchingDays(Keepsake.Study))
    }

    @Test fun longTermProgressAndHiddenItemsSurviveChanges() {
        val entries = (0L..364L).map { GrowthDay(day.plusDays(it),journal=true) }
        val milestones = mapOf(7 to Keepsake.Week,30 to Keepsake.Month,90 to Keepsake.Season,365 to Keepsake.Year)
        for ((n,item) in milestones) {
            val date = day.plusDays(n.toLong()-1)
            assertFalse(item in growthHistory(entries,date.minusDays(1)).unlocks)
            val full = growthHistory(entries,date)
            assertEquals(date,full.unlocks[item])
            assertEquals(n,full.activeDays)
            assertFalse(Keepsake.Return in full.unlocks)
        }
        val now = entries.last().date
        val prefs = mapOf(
            GROWTH_PREF+"scene" to "room", GROWTH_PREF+"window" to "journal",
            GROWTH_PREF+"wall" to "hidden", GROWTH_PREF+"desk" to "invalid"
        )
        val world = growthHistory(entries,now,prefs)
        assertEquals(GrowthScene.Room,world.scene)
        assertEquals(Keepsake.Journal, world.at(Place.Window))
        assertNull(world.at(Place.Wall))
        assertEquals(Keepsake.Season, world.at(Place.Desk))
        assertEquals(Keepsake.Week,growthHistory(entries,now).at(Place.Window))
        val past = growthHistory(emptyList(),day,mapOf(
            GROWTH_PREF+"earned.study" to day.toString(),
            GROWTH_PREF+"earned.week" to "not-a-date"
        ))
        assertEquals(Keepsake.Study,past.at(Place.Shelf))
        assertTrue(past.matchingDays(Keepsake.Study).isEmpty())
        assertFalse(Keepsake.Week in past.unlocks)
    }
}
