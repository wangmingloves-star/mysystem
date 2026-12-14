package com.example.mysystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun WorldArtwork(world: GrowthWorld, hour: Int, modifier: Modifier = Modifier) {
    val appearance = LocalAppearance.current
    val scene = appearance.scene
    val dark = scene.lowLight(LocalDark.current, appearance.mode, hour)
    val colors = scene.colors(dark)
    // Keep artwork coordinates independent of the device layout direction.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.clipToBounds()) {
            val background = if (world.scene == GrowthScene.Map) {
                Modifier.fillMaxWidth().fillMaxHeight(.54f)
            } else {
                Modifier.offset(maxWidth * (190f / 640), maxHeight * (32f / 420))
                    .size(maxWidth * (260f / 640), maxHeight * (184f / 420))
            }
            SceneryArt(scene, dark, background, hour)
            Canvas(Modifier.matchParentSize()) {
                scale(size.width / 640f, size.height / 420f, pivot = Offset.Zero) {
                    val painter = WorldPainter(this, world, dark, colors)
                    if (world.scene == GrowthScene.Map) painter.mountains() else painter.room()
                }
            }
        }
    }
}

internal class WorldPainter(
    val g: DrawScope, val world: GrowthWorld, val dark: Boolean, val colors: JournalColors
) {
    val random = Random(424)
    fun c(day: Int, night: Int = day) = rgb(if (dark) night else day)
    fun tint(day: Int, night: Int, amount: Float = .17f) = lerp(c(day, night), colors.pine, amount)
    val sun = c(0xffdf89, 0xffdc92)
    val ivory = c(0xfff6d8, 0xffdfaf)
    val brick = c(0xcb5942, 0x9e4443)
    val ink = c(0x253e3d, 0x0f1a2e)
    val wood = c(0x704136, 0x352637)
    val amber = c(0xd88745, 0xb97540)
    val air = when (world.today?.mood) {
        "开心" -> c(0xffc366, 0xffb95d)
        "平静" -> c(0x8be6d6, 0x6eecda)
        "烦闷" -> c(0xceaffc, 0xb699eb)
        "低落" -> c(0xa9c5fb, 0x85bbe9)
        "期待" -> c(0xffaea1, 0xff8ea3)
        else -> when (world.today?.energy) {
            "想休息" -> c(0xa4cbe5, 0x93bce7)
            "精力充沛" -> c(0xffb45a, 0xffb36a)
            else -> c(0xffedb9, 0xffd08b)
        }
    }

    fun lit(item: Keepsake) = item in world.unlocks
    fun pt(x: Number, y: Number) = Offset(x.toFloat(), y.toFloat())
    fun rect(x: Number, y: Number, w: Number, h: Number, color: Color, radius: Number = 0) {
        g.drawRoundRect(color, pt(x, y), Size(w.toFloat(), h.toFloat()), CornerRadius(radius.toFloat()))
    }
    fun wash(x: Int, y: Int, w: Int, h: Int, top: Color, bottom: Color) {
        g.drawRect(Brush.verticalGradient(listOf(top, bottom), y.toFloat(), (y+h).toFloat()),
            pt(x, y), Size(w.toFloat(), h.toFloat()))
    }
    fun dot(x: Number, y: Number, r: Number, color: Color) {
        g.drawCircle(color, r.toFloat(), pt(x, y))
    }
    fun ring(x: Number, y: Number, r: Number, color: Color, w: Number = 2) {
        g.drawCircle(color, r.toFloat(), pt(x, y), style = Stroke(w.toFloat()))
    }
    fun oval(x: Number, y: Number, w: Number, h: Number, color: Color) {
        g.drawOval(color, pt(x.toFloat()-w.toFloat()/2, y.toFloat()-h.toFloat()/2),
            Size(w.toFloat(), h.toFloat()))
    }
    fun glow(x: Number, y: Number, r: Number, color: Color) {
        val center = pt(x, y)
        g.drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, r.toFloat()),
            r.toFloat(), center)
    }
    fun line(x: Number, y: Number, a: Number, b: Number, color: Color, w: Number = 2) {
        g.drawLine(color, pt(x, y), pt(a, b), w.toFloat(), StrokeCap.Round)
    }
    fun poly(color: Color, vararg xy: Number) {
        val path = Path()
        path.moveTo(xy[0].toFloat(), xy[1].toFloat())
        for (i in 2 until xy.size step 2) path.lineTo(xy[i].toFloat(), xy[i+1].toFloat())
        path.close()
        g.drawPath(path, color)
    }
    fun curve(color: Color, width: Number, vararg xy: Number) {
        val p = Path()
        p.moveTo(xy[0].toFloat(), xy[1].toFloat())
        for (i in 2 until xy.size step 6) p.cubicTo(
            xy[i].toFloat(), xy[i+1].toFloat(), xy[i+2].toFloat(), xy[i+3].toFloat(),
            xy[i+4].toFloat(), xy[i+5].toFloat()
        )
        g.drawPath(p, color, style = Stroke(width.toFloat(), cap = StrokeCap.Round))
    }
    fun star(x: Int, y: Int, r: Int, color: Color = ivory) {
        poly(color, x, y-r, x+1.5f, y-1.5f, x+r*.72, y, x+1.5f, y+1.5f,
            x, y+r, x-1.5f, y+1.5f, x-r*.72, y, x-1.5f, y-1.5f)
    }

    fun sailboat(x: Int, y: Int) {
        line(x, y-49, x, y, ink, 2)
        poly(ivory, x-2,y-44, x-2,y-4, x-28,y-4)
        poly(c(0xf09957,0xe8ac81), x+3,y-37, x+23,y-4, x+3,y-4)
        poly(brick, x,y-51, x+16,y-47, x,y-42)
        poly(wood, x-33,y, x+32,y, x+18,y+12, x-19,y+12)
        line(x-30,y+1,x+29,y+1,amber,3)
        for (p in -1..1) dot(x+p*12, y+6, 2, ivory)
    }

    fun windmill(x: Int, y: Int, r: Int) {
        val cy = y-r
        poly(ink, x-r*.53, y, x-r*.25, cy, x+r*.25, cy, x+r*.53, y)
        poly(ivory, x-r*.43, y, x-r*.21, cy, x+r*.15, cy, x+r*.25, y)
        poly(brick, x-r*.42,cy, x,cy-r*.47, x+r*.42,cy)
        rect(x-r*.16, y-r*.32, r*.28,r*.32,wood,2)
        repeat(4) {
            val a = it*Math.PI/2+.6
            val dx = r*cos(a)
            val dy = r*sin(a)
            poly(c(0xf9cc78,0xd9ad79), x+dx*.35,y-r+dy*.35,
                x+dx,cy+dy, x+dx-dy*.21,cy+dy+dx*.21, x+dx*.35-dy*.16,cy+dy*.35+dx*.16)
            line(x,cy,x+dx,cy+dy,wood,2)
        }
        dot(x,cy,5,amber)
        dot(x,cy,2,ivory)
    }

    fun balloon(x: Int, y: Int, r: Int) {
        val sienna = c(0xe96f43, 0xd67452)
        glow(x, y, r*1.7, sun.copy(alpha = .31f))
        poly(sienna, x-r*.94,y+r*.42, x+r*.94,y+r*.42, x+r*.25,y+r*1.32, x-r*.25,y+r*1.32)
        dot(x,y,r,sienna)
        oval(x,y+r*.05,r*1.38,r*2.07,ivory)
        oval(x,y+r*.12,r*.68,r*2.22,sienna)
        line(x-r*.26,y+r*1.25,x-r*.22,y+r*1.7,wood,1.6)
        line(x+r*.26,y+r*1.25,x+r*.22,y+r*1.7,wood,1.6)
        rect(x-r*.27,y+r*1.56,r*.54,r*.42,wood,3)
        rect(x-r*.29,y+r*1.53,r*.58,r*.14,amber,2)
    }
}
