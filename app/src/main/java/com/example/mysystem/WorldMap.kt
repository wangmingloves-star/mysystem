package com.example.mysystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.sin
import kotlin.random.Random

internal fun WorldPainter.mountains() {
    val moss = tint(0x95bc73, 0x33565b)
    val pine = tint(0x335e4e, 0x163549)
    val field = tint(0xb5ce73, 0x486960)
    val leaf = tint(0x669351, 0x2b5658)
    val water = tint(0x52bfcb, 0x285a78)
    val foam = c(0xf2fdda, 0x95dce2)
    val shale = c(0x678289, 0x2c4354)
    val haze = c(0xfdf4cb, 0x454b77)
    wash(0,0,640,225,air.copy(alpha = if (world.today?.pulse == true) .23f else .04f),haze.copy(alpha=.52f))
    if (lit(Keepsake.Season)) {
        poly(shale,80,213,175,140,244,110,275,114,407,209)
        poly(c(0x9ebba3,0x496482),126,183,178,138,266,111,238,141,226,169)
        poly(ink,233,112,238,88,273,88,280,112)
        rect(236,89,23,22,ivory)
        dot(255,87,21,c(0x486b77,0x557ca0))
        rect(231,87,50,6,ink,3)
        line(259,81,281,61,ink,7)
        line(278,60,283,65,sun,4)
        for (i in 0..2) rect(240+i*7,97,3,8,amber)
    }
    // Three independent ridgelines keep the current illustration visible above the valley.
    poly(tint(0x819d92,0x364966),0,134,68,146,152,182,242,151,281,132,344,160,453,144,
        513,156,590,117,640,139,640,286,0,286)
    poly(moss,0,171,84,166,169,179,225,187,358,159,489,182,581,148,640,154,640,448,0,448)
    for (x in 0..640 step 9) {
        val y = (173+11*sin(x/50.0)).toInt()
        fir(x,y+random.nextInt(3,16),random.nextInt(12,26),pine.copy(alpha=.55f))
    }
    poly(field,188,191,288,169,395,173,500,192,565,182,640,157,640,434,202,436)
    poly(moss,126,249,324,223,420,247,541,216,640,211,640,433,91,433)
    poly(leaf,388,295,543,247,640,250,640,437,226,437)
    poly(field,119,379,309,301,441,322,552,296,640,278,640,431,128,431)
    repeat(280) {
        val x = random.nextInt(640)
        val y = random.nextInt(194,420)
        line(x,y,x+random.nextInt(1,7),y-1,if(it%2==0) pine.copy(alpha=.2f) else ivory.copy(alpha=.32f),1.9)
    }
    // The water broadens toward the foreground. Reflection strokes stay inside each bend.
    val bank = arrayOf<Number>(208,178, 278,196,106,200,176,248, 281,317,46,333,176,452)
    curve(leaf,55,*bank)
    curve(foam,43,*bank)
    curve(water,38,*bank)
    curve(foam,110,173,309,138,333,97,381,161,438)
    curve(water,102,173,309,138,333,97,381,161,438)
    curve(c(0x3ea2b7,0x18476a),48,175,310,141,335,102,378,163,439)
    repeat(60) {
        val y = random.nextInt(322,426)
        val x = 117+((y-378)*(y-378)/90)+random.nextInt(-13,36)
        line(x,y,x+random.nextInt(3,17),y,foam.copy(alpha = .59f),random.nextInt(1,4))
    }
    repeat(8) {
        val y = 195+it*6
        val x = 185+(18*sin(it+.9)).toInt()
        line(x,y,x+10,y,foam.copy(alpha=.55f))
    }
    if (lit(Keepsake.Month)) {
        oval(49,301,118,35,foam)
        oval(49,298,112,35,shale)
        oval(49,292,112,32,field)
        windmill(54,290,34)
    }
    if (lit(Keepsake.Week)) sailboat(145,360)
    // A pearl marks the next recording day on a meandering trail. The count
    // advances once a day even if a large number of notes are added together.
    val path = arrayOf<Number>(77,202,114,237,224,222,280,248,360,288,450,234,497,320,530,375,401,390,429,445)
    curve(wood.copy(alpha=.27f),19,*path)
    curve(c(0xd1955a,0x906553),16,*path)
    curve(c(0xf9da93,0xc28b6a),11,*path)
    repeat(12) {
        val x = 135+it*9
        val y = 227 + (it-6)*(it-6)/9
        line(x,y-10,x-2,y+14,wood,10)
        line(x,y-10,x-2,y+11,if (it%2==0) amber else c(0xc58248,0xa57051),7)
        if (it%3==0) line(x,y-20,x,y-9,wood,4)
    }
    curve(wood,3,134,211,166,206,201,206,234,211)
    fun waypoint(i: Int): androidx.compose.ui.geometry.Offset {
        // Skip the hidden ends of the trail behind the lighthouse and below the frame.
        val progress = .31f + 2.47f * i / (GrowthWorld.ROUTE_STEPS - 1)
        val k = progress.toInt()*6
        val t = progress - progress.toInt()
        val a = 1-t
        fun coordinate(axis: Int): Float {
            fun v(j: Int) = path[k+axis+2*j].toFloat()
            return a*a*a*v(0) + 3*a*a*t*v(1) + 3*a*t*t*v(2) + t*t*t*v(3)
        }
        return pt(coordinate(0), coordinate(1))
    }
    repeat(minOf(world.activeDays,GrowthWorld.ROUTE_STEPS)) { i ->
        val (x,y) = waypoint(i)
        glow(x,y,11,sun.copy(alpha=.89f))
        dot(x,y,3.3,ivory)
    }
    if (lit(Keepsake.Study)) {
        oval(88,214,98,17,ink.copy(alpha=.26f))
        poly(wood,63,212,77,138,101,138,115,212)
        poly(ivory,66,211,79,139,99,139,111,211)
        poly(brick,72,179,76,158,102,158,106,179)
        poly(ink.copy(alpha=.28f),90,139,100,139,112,211,94,211)
        rect(81,192,12,20,ink,5)
        rect(75,123,27,19,ink,2)
        rect(79,126,18,14,sun,2)
        poly(brick,69,124,88,108,108,124)
        line(88,108,88,100,wood,2)
        line(71,144,106,144,wood,5)
        glow(88,133,42,sun)
        poly(sun.copy(alpha=.28f),88,129,193,99,187,142,88,136)
        repeat(minOf(6, world.studyDays)) {
            val x = 106+it*15
            val y = 218+it*2
            line(x,y-12,x,y,wood,2)
            glow(x,y-12,10,sun)
            dot(x,y-12,3.5,ivory)
        }
    }
    for (x in listOf(9,24,121,137,252,330,342,372,449,467,483,599,615,637)) {
        fir(x,random.nextInt(180,210),random.nextInt(32,70),pine)
    }
    if (lit(Keepsake.Original)) {
        line(288,220,288,149,wood,4)
        poly(brick,288,150,327,158,318,163,327,170,288,167)
        star(301,160,6)
        dot(288,148,4,sun)
    }
    if (lit(Keepsake.Explore)) {
        oval(405,227,111,18,ink.copy(alpha=.26f))
        poly(amber,355,225,380,179,426,180,458,225)
        poly(sun,355,225,380,179,405,225)
        poly(wood,369,225,380,197,393,225)
        line(381,179,428,180,wood,3)
        line(427,181,456,225,wood,2)
        line(377,179,347,222,ivory,1.2)
        line(427,181,466,224,ivory,1.2)
        glow(365,236,22,sun)
        line(352,241,377,241,wood,5)
        poly(brick,354,239,364,221,374,239)
        poly(sun,360,239,365,227,370,239)
        repeat(minOf(world.adventureDays,7)) { dot(387+it*6,186,1.9,ivory) }
    }
    if (lit(Keepsake.Breeze)) {
        line(550,134,548,224,wood,10)
        line(548,202,523,170,wood,6)
        line(548,187,581,160,wood,5)
        for ((x,y) in listOf(520 to 153,550 to 138,577 to 145,551 to 160)) {
            dot(x,y,29,pine)
            dot(x-4,y-5,25,leaf)
            dot(x-10,y-14,16,lerp(moss,air,.35f))
        }
        for (i in 0..2) {
            val x = 569+i*9
            val y = 183+i*6
            line(x,162,x,y,ivory,1.2)
            line(x,y,x,y+11,air,4)
        }
        glow(553,142,67,air.copy(alpha=.36f))
    }
    if (lit(Keepsake.Return)) balloon(149,56,27)
    for (x in listOf(14,37,235,254,273,569,583,625,643)) {
        fir(x,random.nextInt(278,345),random.nextInt(58,116),pine)
    }
    // The inn is visible right away, its windows light up on the first day.
    oval(506,332,160,27,ink.copy(alpha=.25f))
    rect(452,280,104,51,wood)
    rect(455,280,56,50,c(0xf2bf80,0xb48068))
    poly(c(0xc86744,0x89414c),438,285,478,237,535,237,573,285)
    rect(526,223,14,35,wood)
    rect(523,220,20,6,brick)
    poly(c(0xf5d196,0xb3816c),448,286,478,243,514,286)
    line(443,285,478,240,wood,6)
    line(478,240,515,285,wood,6)
    line(515,285,570,285,wood,6)
    line(478,237,535,237,amber,4)
    rect(466,299,21,33,wood,5)
    dot(482,316,2,sun)
    for ((x,y) in listOf(478 to 271,499 to 306,532 to 305)) {
        rect(x-9,y-10,18,20,wood,4)
        rect(x-7,y-8,14,16,if (lit(Keepsake.Start)) sun else shale,2)
        line(x,y-8,x,y+8,wood,1.5)
        line(x-7,y,x+7,y,wood,1.5)
        if (lit(Keepsake.Start)) glow(x,y,26,sun.copy(alpha=.68f))
    }
    poly(pine,0,359,65,390,113,433,0,434)
    poly(leaf,472,398,546,359,645,346,645,430,440,430)
    if (lit(Keepsake.Journal)) {
        val flowerColors = listOf(ivory,sun,air,c(0xff9985,0xe77a8c))
        val gen = Random(99)
        repeat(20+minOf(world.journalDays,35)) { i ->
            val x = gen.nextInt(276,402)
            val y = gen.nextInt(336,419)
            line(x,y,x-2,y+11,pine,2)
            for (j in -1..1) dot(x+j*3, y-j*j*2, 3, flowerColors[i%4])
            dot(x,y-2,1.8,amber)
        }
        repeat(minOf(world.journalDays,5)) { fir(306+it*12,319,36+it*4,pine) }
    }
    repeat(13) {
        val x = random.nextInt(489,640)
        val y = random.nextInt(380,430)
        oval(x,y,24,13,pine)
        oval(x-3,y-3,18,11,leaf)
    }
    if (lit(Keepsake.Reflection)) {
        glow(574,55,48,air.copy(alpha=.74f))
        star(574,55,21)
    }
    if (lit(Keepsake.Year)) {
        val stars = listOf(332 to 32,370 to 68,406 to 51,452 to 74,466 to 31,490 to 48)
        stars.zipWithNext().forEach { (a,b) -> line(a.first,a.second,b.first,b.second,ivory,1.5) }
        for ((x,y) in stars) { glow(x,y,18,sun); star(x,y,9) }
    }
    repeat(minOf(world.journalDays+if (dark) 25 else 0,75)) {
        star(random.nextInt(640),random.nextInt(124),random.nextInt(2,6))
    }
    world.routeMarker?.let { index ->
        val (x,y) = waypoint(index)
        glow(x,y,19,sun.copy(alpha=.8f))
        dot(x,y,8,wood)
        dot(x,y,6,ivory)
        dot(x,y,3.5,brick)
    }
}

private fun WorldPainter.fir(x: Int, y: Int, h: Int, tone: Color) {
    line(x,y-h*.5,x,y,wood,h*.07)
    for (i in 0..2) {
        val width = h*(.27-.04*i)
        val base = y-h*(.13+.16*i)
        poly(tone, x-width,base, x,base-h*.54, x+width,base)
        poly(lerp(tone,sun,.12f),x-width,base,x,base-h*.54,x-width*.22,base-h*.09)
    }
}
