package com.example.mysystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class AppearanceTest {
    @Test fun stableSettingsAndDailyCycle() {
        val day = LocalDate.of(2026,12,12)
        assertEquals(Appearance(), Appearance.decode(""))
        assertEquals(Appearance(), Appearance.decode("unknown|dark|42"))
        assertEquals(Appearance(Scenery.Space), Appearance.decode("space|missing|oops"))
        val scenes = Scenery.entries
        assertEquals(17, scenes.map { it.id }.distinct().size)
        for(scene in scenes) for(mode in LightMode.entries) {
            val fixed = Appearance(scene,mode)
            assertEquals(fixed, Appearance.decode(fixed.encode()))
            assertEquals(scene, fixed.on(day.plusDays(7)))
            val rotation = fixed.copy(firstDay=day.toEpochDay())
            assertEquals(rotation, Appearance.decode(rotation.encode()))
            assertEquals(scene, rotation.on(day))
            val tomorrow = day.plusDays(1)
            assertEquals(scene, rotation.startingOn(tomorrow).on(tomorrow))
            assertEquals(fixed, fixed.startingOn(tomorrow))
            assertEquals(scene, rotation.on(day.plusDays(scenes.size.toLong())))
            assertEquals(scenes.toSet(), scenes.indices.map { rotation.on(day.minusDays(it.toLong())) }.toSet())
        }
        for(dark in listOf(false,true)) {
            assertEquals(dark,LightMode.System.isDark(dark))
            assertFalse(LightMode.Light.isDark(dark))
            assertTrue(LightMode.Dark.isDark(dark))
        }
    }

    @Test fun textContrastInEveryPalette() {
        for(scene in Scenery.entries) for(dark in listOf(false,true)) {
            fun check(text: Color, bg: Color) {
                val l1=text.luminance()
                val l2=bg.luminance()
                val ratio=(maxOf(l1,l2)+.05)/(minOf(l1,l2)+.05)
                assertTrue("$scene dark=$dark $text on $bg contrast $ratio",ratio >= 4.5)
            }
            with(scene.colors(dark)) {
                for(bg in listOf(surface,paper,surfaceWarm)){
                    check(ink,bg)
                    check(muted,bg)
                    check(pine,bg)
                }
                check(pine,pineSoft)
                check(pineDeep,pineSoft)
                check(amber,amberSoft)
                check(coral,coralSoft)
                for(bg in listOf(pine,amber,coral)) check(onAccent,bg)
            }
        }
    }
}
