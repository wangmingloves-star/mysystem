package com.example.mysystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

internal fun WorldPainter.room() {
    val wall = tint(0xf7dda9,0x344363,.14f)
    val walnut = c(0xa65d39,0x674045)
    val edge = c(0xf2b76d,0xb27857)
    val green = tint(0x427f72,0x1b4851)
    val glow = air.copy(alpha=if (dark) .39f else .48f)
    // Three sections leave an actual opening for the live theme illustration.
    rect(0,0,190,330,wall)
    rect(449,0,191,330,wall)
    rect(189,0,262,33,wall)
    rect(189,215,262,115,wall)
    wash(0,0,640,240,wood.copy(alpha=.17f),Color.Transparent)
    for (x in 0..640 step 23) {
        if (x !in 186..455) line(x,0,x,248,wood.copy(alpha=.10f),1.5)
    }
    rect(0,246,640,88,walnut)
    for (x in 0..640 step 26) {
        line(x,255,x,327,wood,2)
        line(x+2,255,x+2,327,edge.copy(alpha=.56f),1.5)
    }
    for ((y,h) in listOf(0 to 12,241 to 11,321 to 12)) {
        rect(0,y,640,h,wood)
        line(0,y+2,640,y+2,edge,3)
    }
    wash(0,333,640,90,c(0xc28651,0x654449),c(0xd8a161,0x8c5650))
    for (x in -100..800 step 68) line(x,333,x+(x-320)*.28,420,wood.copy(alpha=.46f),2)
    for (y in listOf(351,379,410)) line(0,y,640,y,wood.copy(alpha=.46f),2)
    repeat(90) {
        val x = random.nextInt(640)
        val y = random.nextInt(336,420)
        line(x,y,x+random.nextInt(5,22),y,edge.copy(alpha=.52f),1.5)
    }
    poly(glow,190,212,444,212,225,453,-120,453)
    oval(311,378,415,98,wood.copy(alpha=.4f))
    oval(311,372,415,98,green)
    oval(311,371,390,85,edge)
    oval(311,371,375,79,brick)
    oval(311,371,341,66,c(0xf4c77d,0xbc8469))
    oval(311,371,311,56,green)
    repeat(9) {
        val x = 191+it*30
        poly(edge,x-11,371,x,364,x+11,371,x,378)
        dot(x,371,3,brick)
    }
    // Oak casement, glass highlights, curtain folds and brass tiebacks.
    for (x in listOf(185,449)) {
        rect(x,25,11,193,wood)
        rect(x+3,27,5,190,edge)
    }
    for (y in listOf(25,211)) {
        rect(181,y,277,10,wood)
        line(185,y+3,454,y+3,edge,3)
    }
    rect(316,34,7,177,wood)
    rect(192,83,256,6,wood)
    line(318,34,318,208,edge)
    line(191,85,446,85,edge)
    poly(ivory.copy(alpha=.15f),203,35,265,35,193,173,193,62)
    poly(ivory.copy(alpha=.14f),358,35,376,35,326,123,326,92)
    line(165,28,472,28,wood,6)
    dot(165,28,7,edge)
    dot(472,28,7,edge)
    for (dir in listOf(1,-1)) {
        val x = if (dir == 1) 180 else 458
        poly(green,x-6*dir,30,x+62*dir,30,x+40*dir,97,x+14*dir,145,
            x+39*dir,216,x-14*dir,217,x-7*dir,140)
        for (i in 0..3) {
            curve(lerp(green,ivory,.16f),4,x+dir*(10+i*12),33,x+dir*16,143,x-dir*2,110,x+dir*(2+i*9),212)
        }
        line(x-dir*7,142,x+dir*16,144,sun,6)
        line(x+dir*16,144,x+dir*23,163,sun,2)
        dot(x+dir*23,164,4,amber)
    }
    rect(163,218,312,13,wood,3)
    rect(161,216,315,8,edge,3)
    glow(313,139,161,glow)
    // The shelf grows a new lower cabinet at one month.
    rect(23,83,141,219,wood.copy(alpha=.34f),7)
    rect(18,77,142,217,walnut,6)
    rect(28,87,122,197,wood)
    for (y in listOf(77,172,232,282)) {
        rect(14,y,150,10,walnut,2)
        line(15,y,163,y,edge,3)
    }
    val spines = listOf(green,brick,amber,ivory,c(0x649ab1,0x53659c))
    repeat(2+minOf(world.studyDays,8)) { i ->
        val x = 30+i*11
        val h = 28+(i*17)%21
        rect(x,232-h,10,h,spines[i%spines.size],2)
        line(x+2,240-h,x+7,240-h,sun,1.5)
        line(x+2,227,x+7,227,sun,1.5)
    }
    for (i in 0..2) {
        rect(37+i*3,272-10*i,56,8,spines[i],2)
        rect(44+i*3,274-10*i,49,4,ivory)
    }
    rect(106,253,32,27,amber,3)
    rect(103,250,38,6,edge,3)
    rect(116,262,12,4,wood,2)
    if (lit(Keepsake.Month)) {
        rect(19,295,141,61,walnut)
        for (x in listOf(26,91)) {
            rect(x,300,58,48,wood,5)
            rect(x+3,303,52,42,walnut,5)
            dot(x+29,311,4,sun)
        }
    } else {
        for (x in listOf(21,146)) rect(x,289,11,67,wood,4)
    }
    // A reading chair appears after seven recording days.
    if (lit(Keepsake.Week)) {
        oval(248,370,136,23,ink.copy(alpha=.35f))
        for (x in listOf(192,286)) line(x,339,x-6,373,wood,8)
        rect(193,258,111,90,wood,24)
        rect(193,253,111,89,green,22)
        rect(202,259,94,70,lerp(green,ivory,.15f),20)
        for (x in listOf(225,248,273)) dot(x,279,3,green)
        rect(188,311,118,40,green,12)
        rect(195,309,107,25,lerp(green,ivory,.21f),11)
        for (x in listOf(179,296)) rect(x,292,23,55,green,10)
        poly(amber,214,296,248,282,261,311,227,319)
        poly(sun,222,298,244,290,253,308,231,313)
    }
    // Travellers' pinboard with postcards. The object hung here is independent.
    rect(485,38,114,118,wood.copy(alpha=.29f),8)
    rect(480,32,114,118,wood,6)
    rect(485,37,104,108,edge,4)
    rect(488,40,98,102,ivory,3)
    rect(495,47,84,88,c(0xecce95,0x946c63))
    for (x in listOf(492,582)) for (y in listOf(44,139)) dot(x,y,1.9,amber)
    if (lit(Keepsake.Season)) {
        rect(465,165,150,8,wood,2)
        for (i in 0..7) {
            val x = 478+i*16
            val y = 187+(i-4)*(i-4)
            line(x,169,x,y,wood,1.2)
            glow(x,y,11,sun)
            dot(x,y,3,ivory)
        }
    }
    oval(482,382,262,28,ink.copy(alpha=.25f))
    for (x in listOf(378,580)) {
        rect(x,282,19,103,wood,4)
        rect(x+3,282,6,100,walnut,2)
    }
    rect(376,289,224,26,wood)
    rect(530,299,69,62,walnut,3)
    for (y in listOf(303,329)) {
        rect(532,y,64,23,wood,3)
        rect(535,y+1,58,19,walnut,3)
        dot(565,y+10,3,sun)
    }
    poly(edge,359,292,380,269,590,269,614,292)
    rect(358,290,257,12,wood,3)
    line(358,291,614,291,amber,4)
    // Brass desk lamp, open paper and pencil cup.
    line(402,272,385,235,ink,5)
    line(385,235,420,212,ink,5)
    dot(385,235,6,amber)
    oval(402,275,43,9,ink)
    if (lit(Keepsake.Start)) {
        poly(sun.copy(alpha=.18f),411,228,446,215,511,285,412,285)
        glow(433,226,61,air.copy(alpha=.67f))
        dot(432,224,9,ivory)
    }
    poly(green,403,231,410,211,425,205,447,216)
    line(403,231,447,216,amber,4)
    poly(ivory,419,275,456,275,471,287,430,287)
    for (i in 0..2) line(430+i*3,278+i*3,448+i*3,278+i*3,amber,1)
    if (world.studyDays>0) {
        repeat(minOf(world.studyDays,5)) { i ->
            line(571+i*2,265,560+i*7,239-i*3,spines[i],3)
        }
        rect(565,252,22,25,green,3)
        line(566,254,586,254,edge,2)
    }
    if (lit(Keepsake.Journal)) sprout(261,216,world.journalDays)
    if (lit(Keepsake.Explore)) {
        line(46,76,46,42,wood,2)
        poly(brick,46,42,75,51,46,60)
        oval(46,75,29,5,wood)
    }
    if (lit(Keepsake.Year)) {
        curve(wood,3,159,10,258,41,371,41,471,10)
        repeat(11) { i -> star(171+i*28,40-(i-5)*(i-5),7,sun) }
    }
    Place.entries.forEach { slot -> world.at(slot)?.let { souvenir(it) } }
    // Deterministic dust motes, no timers or GPU work while the screen is idle.
    if (world.today?.pulse==true) {
        repeat(26) { dot(random.nextInt(197,452),random.nextInt(64,270),random.nextInt(1,3),air) }
    }
}

private fun WorldPainter.sprout(x: Int, y: Int, leaves: Int) {
    val green = tint(0x43734d,0x335461)
    for (i in 0 until minOf(6,leaves+2)) {
        val dx = if (i%2==0) -1 else 1
        val tip = x+dx*(7+i*4)
        val top = y-58+(i*13)%22
        line(x,y-19,tip,top,green,2.6)
        oval(tip,top,19,13,if(i%2==0) green else tint(0x74a953,0x509676))
        if (i%3==0) dot(tip+2,top-5,5,sun)
    }
    poly(brick,x-17,y-22,x+17,y-22,x+12,y,x-12,y)
    rect(x-19,y-25,38,7,amber,2)
    line(x-12,y-14,x+12,y-14,ivory,3)
}

private fun WorldPainter.souvenir(item: Keepsake) {
    val teal = tint(0x326a70,0x2b4561)
    when(item) {
        Keepsake.Start -> {
            rect(488,234,39,42,wood,6)
            rect(492,238,31,34,sun,4)
            line(507,236,507,274,wood,3)
            poly(brick,482,237,507,218,533,237)
            ring(507,218,6,wood)
            glow(507,255,47,air.copy(alpha=.72f))
            star(506,254,13)
        }
        Keepsake.Explore -> {
            oval(509,279,64,9,wood)
            dot(509,250,29,amber)
            dot(509,250,24,ivory)
            ring(509,250,20,teal,1.5)
            poly(brick,493,266,505,245,525,233,514,254)
            poly(teal,493,266,505,245,514,254)
            dot(509,250,4,sun)
        }
        Keepsake.Study -> {
            for (i in 0..4) {
                val x = 51+i*17
                val y = 108+i*13%26
                rect(x,y,16,172-y,listOf(teal,amber,brick,ivory,teal)[i],3)
                line(x+3,y+6,x+13,y+6,sun,2)
                line(x+3,165,x+13,165,sun,2)
                star(x+8,y+18,5,sun)
            }
        }
        Keepsake.Journal -> sprout(360,216,5)
        Keepsake.Breeze -> {
            line(537,49,537,68,wood,2)
            dot(537,83,23,teal)
            rect(513,83,48,6,amber,2)
            for (i in 0..4) {
                val x = 517+i*10
                line(x,89,x,104+i*4,wood,1.5)
                line(x,101,x,113+i*4,air,4)
            }
            star(537,75,8)
        }
        Keepsake.Reflection -> {
            rect(55,103,70,69,ivory,5)
            rect(55,103,70,65,brick,5)
            rect(59,101,7,69,amber,2)
            rect(74,115,38,34,ivory,2)
            poly(teal,76,146,92,122,110,146)
            dot(101,124,4,sun)
        }
        Keepsake.Original -> {
            rect(501,66,72,53,ivory)
            rect(506,71,62,37,teal)
            dot(518,82,6,sun)
            poly(amber,505,108,536,79,567,108)
            poly(brick,530,108,553,89,567,108)
            dot(537,64,5,brick)
        }
        Keepsake.Return -> balloon(361,172,22)
        Keepsake.Week -> sailboat(361,204)
        Keepsake.Month -> windmill(95,172,32)
        Keepsake.Season -> {
            line(504,239,481,278,wood,5)
            line(504,239,528,278,wood,5)
            line(504,239,504,279,wood,4)
            line(478,246,531,219,teal,15)
            line(519,225,534,218,amber,21)
            line(532,207,542,226,ink,5)
            dot(504,239,6,sun)
        }
        Keepsake.Year -> {
            dot(537,91,38,teal)
            ring(537,91,34,amber)
            val points = listOf(511 to 85,525 to 108,543 to 80,548 to 95,560 to 77)
            points.zipWithNext().forEach { (a,b) -> line(a.first,a.second,b.first,b.second,sun,1.4) }
            for ((x,y) in points) star(x,y,6)
        }
    }
}
