package com.example.mysystem

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import kotlin.math.roundToInt

private data class Tile(@DrawableRes val sheet: Int, val cell: Int)

internal fun Scenery.lowLight(dark: Boolean, mode: LightMode, hour: Int) =
    this == Scenery.Aurora || this == Scenery.Space || this == Scenery.Starry || this == Scenery.Cyber ||
        dark || (mode == LightMode.System && hour !in 6..18)

// The 2-by-4 sheets use reading order. Keep tile IDs independent of the order in the picker.
private fun Scenery.tile(lowLight: Boolean, hour: Int): Tile {
    val nature = if (lowLight) R.drawable.scenery_moonlight else R.drawable.scenery_nature
    val studio = if (lowLight) R.drawable.scenery_studio_night else R.drawable.scenery_studio
    return when (this) {
        Scenery.Mountains -> Tile(nature, 0)
        Scenery.Ocean -> Tile(nature, 1)
        Scenery.Lake -> Tile(nature, 2)
        Scenery.Forest -> Tile(nature, 3)
        Scenery.Desert -> Tile(nature, 4)
        Scenery.Beach -> Tile(nature, 5)
        Scenery.Blossom -> Tile(nature, 6)
        Scenery.Aurora -> Tile(nature, 7)
        Scenery.Starry -> Tile(R.drawable.scenery_studio, 0)
        Scenery.Space -> Tile(R.drawable.scenery_studio, 1)
        Scenery.Cyber -> Tile(R.drawable.scenery_studio, 2)
        Scenery.Dragon -> Tile(studio, 3)
        Scenery.Laugh -> Tile(R.drawable.scenery_studio_night, when {
            lowLight -> 1
            hour in 6..10 -> 0
            else -> 2
        })
        Scenery.Ink -> Tile(studio, 4)
        Scenery.Abstract -> Tile(studio, 5)
        Scenery.Balloon -> Tile(studio, 6)
        Scenery.Koi -> Tile(studio, 7)
    }
}

// Decode each shared sheet just once off the main thread, including when several tiles appear together.
private object LandscapeImages {
    private val images = LruCache<Int, ImageBitmap>(3)
    fun cached(id: Int) = images.get(id)

    @Synchronized
    fun load(resources: Resources, @DrawableRes id: Int) = cached(id) ?:
        BitmapFactory.decodeResource(resources, id).asImageBitmap().also { images.put(id, it) }
}

@Composable
internal fun SceneryArt(scene: Scenery, lowLight: Boolean, modifier: Modifier, hour: Int = 12,
                        level: Int = 1, caption: Boolean = false) {
    val tile = scene.tile(if (scene == Scenery.Aurora) LocalDark.current else lowLight, hour)
    val resources = LocalResources.current
    val image by key(tile.sheet) {
        produceState(LandscapeImages.cached(tile.sheet)) {
            if (value == null) value = withContext(Dispatchers.IO) { LandscapeImages.load(resources,tile.sheet) }
        }
    }
    val background = if (lowLight) scene.night.paper else scene.day.pineSoft
    Canvas(if (image == null) modifier else modifier.testTag("art-${scene.id}")) {
        drawRect(background)
        val sheet = image ?: return@Canvas
        val width = minOf(size.width, size.height * 2.52f).roundToInt()
        val left = size.width.roundToInt() - width
        // Inset by three source pixels to keep the neighbouring panels out of filtered edges.
        val x = sheet.width * (tile.cell % 2) / 2
        val y = sheet.height * (tile.cell / 2) / 4
        drawImage(sheet, srcOffset=IntOffset(x+3,y+3), srcSize=IntSize(sheet.width/2-6,sheet.height/4-6),
            dstOffset=IntOffset(left,0), dstSize=IntSize(width,size.height.roundToInt()),
            filterQuality=FilterQuality.Low)
        if (left > 0) drawRect(Brush.horizontalGradient(listOf(background,background.copy(alpha=0f)),
            left.toFloat(),left+width*.42f))
        if (!lowLight && hour in 16..18) drawRect(rgb(0xff9f50).copy(alpha=.09f))
        if (caption) {
            drawCaptionShade(lowLight)
            if (scene == Scenery.Mountains) drawTrail(level, left, width)
        }
    }
}

private fun DrawScope.drawTrail(level: Int, left: Int, width: Int) {
    val points = listOf(.59f to .96f,.67f to .91f,.715f to .82f,.78f to .755f,.81f to .655f,.78f to .59f)
    points.take(level).forEach { (x,y) ->
        val center = Offset(left+width*x, size.height*y)
        val r = 6.dp.toPx()
        drawCircle(Brush.radialGradient(listOf(rgb(0xffb429),Color.Transparent),center,r),r,center)
        drawCircle(rgb(0xfff4bc),2.dp.toPx(),center)
    }
}

private fun DrawScope.drawCaptionShade(lowLight: Boolean) {
    val sky = if(lowLight) rgb(0x081326) else rgb(0xfffcf3)
    val upper = Offset(size.width*.15f,size.height*.16f)
    scale(2.1f,1f,upper) {
        drawCircle(Brush.radialGradient(0f to sky.copy(alpha=.68f),.5f to sky.copy(alpha=.46f),
            1f to sky.copy(alpha=0f),center=upper,radius=size.height*.65f),size.height*.65f,upper)
    }
}

@Composable
internal fun LandscapeBanner(now: LocalDateTime, footprints: Int? = null) {
    val appearance=LocalAppearance.current
    val scene=appearance.scene
    val dark=scene.lowLight(LocalDark.current,appearance.mode,now.hour)
    val ink=if(dark)rgb(0xfffaf0) else scene.day.ink
    val rank=chapterRank(footprints ?: 0)
    val day=now.toLocalDate()
    val greeting=when(now.hour) {
        in 6..9 -> "早安，出发吧"
        in 10..15 -> when (scene) {
            Scenery.Laugh -> "先笑一个！"
            Scenery.Dragon -> "发会儿呆吧"
            Scenery.Space -> "你好，地球人"
            else -> "今天，去发现"
        }
        in 16..18 -> "趁天色还亮"
        else -> "今夜，慢一点"
    }
    val label = if (footprints == null) "${scene.group.title}  ·  ${appearance.mode.title}"
        else "Lv.${rank.level}  ${rank.name}  ·  $footprints 处足迹"
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))){
        SceneryArt(scene,dark,Modifier.matchParentSize(),now.hour,rank.level,caption=true)
        Column(Modifier.padding(start=20.dp,top=16.dp,end=12.dp,bottom=14.dp).heightIn(min=115.dp)){
            Text("${day.monthValue} 月 ${day.dayOfMonth} 日    ${weekdayZh(day)}",fontSize=13.sp,color=ink,fontWeight=FontWeight.Medium)
            Text(if (footprints == null) scene.title else greeting,fontSize=23.sp,
                lineHeight=32.sp,color=ink,fontWeight=FontWeight.Bold)
            Spacer(Modifier.height(36.dp))
            Text(label,modifier=Modifier.background(
                if(dark)rgb(0x0b142b).copy(alpha=.72f) else rgb(0xfffff7).copy(alpha=.83f),
                RoundedCornerShape(50)).padding(horizontal=10.dp,vertical=4.dp),
                color=ink,fontSize=12.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium)
        }
    }
}
