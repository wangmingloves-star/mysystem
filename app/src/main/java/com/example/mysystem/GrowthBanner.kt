package com.example.mysystem

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

internal const val WORLD_LINK = "冒险地图 · 小屋收藏"

// Keep recording earned items when a day changes, even if the gallery is never opened.
@Composable
private fun rememberGrowth(db: AppDb, day: LocalDate, refresh: Int = 0): MutableState<GrowthWorld?> {
    val revision = LocalRevision.current
    val notice = LocalNotice.current
    val state = remember(db, day) { mutableStateOf<GrowthWorld?>(null) }
    LaunchedEffect(db, day, revision, refresh) {
        try {
            state.value = withContext(Dispatchers.IO) { db.growthWorld(day) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            notice("暂时无法读取成长记录 · " + e.localizedMessage)
        }
    }
    return state
}

@Composable
internal fun HomeScenery(db: AppDb, now: LocalDateTime, total: Int, onCalendar: (LocalDate) -> Unit) {
    val day = now.toLocalDate()
    val world by rememberGrowth(db, day)
    var stats by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.clickable(role=Role.Button) { stats=true }.journalDescription("查看累计足迹")) {
        LandscapeBanner(now, total)
    }
    if (stats) {
        FootprintStats(db, total, world?.activeDays, { stats=false }) {
            stats=false
            onCalendar(day)
        }
    }
}

@Composable
internal fun GrowthBanner(
    db: AppDb, now: LocalDateTime, total: Int, changed: () -> Unit,
    openState: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
    onCalendar: (LocalDate) -> Unit
) {
    val day = now.toLocalDate()
    val notice = LocalNotice.current
    var open by openState
    var stats by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val state = rememberGrowth(db, day, refresh)
    val ready = state.value != null
    val world = state.value ?: GrowthWorld()
    fun save(key: String, value: String, updated: GrowthWorld) {
        try {
            db.setPref(GROWTH_PREF + key, value)
            state.value = updated
            refresh++
            changed()
        } catch (e: Exception) {
            notice("没有保存这次调整 · " + e.localizedMessage)
        }
    }
    val rank = chapterRank(total)
    val palette = JournalPalette
    Surface(
        onClick = {
            open = true
            if (!ready) refresh++
        },
        modifier = Modifier.fillMaxWidth().journalDescription("打开成长世界"),
        shape = RoundedCornerShape(22.dp), color = palette.pineSoft,
        border = BorderStroke(1.dp, palette.line)
    ) {
        BoxWithConstraints {
            val panorama = maxWidth > 510.dp
            val compact = maxWidth < 305.dp
            val artWidth = minOf(368.dp, maxWidth * (if (panorama) .56f else .62f))
            val labelColor = palette.pineDeep
            Box(Modifier.matchParentSize()) {
                Box(Modifier.align(Alignment.CenterEnd).width(artWidth).fillMaxHeight()) {
                    WorldArtwork(world,now.hour,Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                        0f to palette.pineSoft, .34f to palette.pineSoft.copy(alpha=0f)
                    )))
                }
            }
            Column(
                Modifier.heightIn(min=artWidth * .55f)
                    .padding(start = if (compact) 12.dp else 17.dp, top = 12.dp, bottom = 3.dp)
                    .fillMaxWidth(if (panorama) .50f else .71f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(WORLD_LINK, color = labelColor, fontSize = 13.sp, lineHeight = 19.sp,
                    fontWeight=FontWeight.Medium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (ready) "已走过 ${world.activeDays} 天" else "正在整理足迹…",
                        color = labelColor, fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 18.sp else 20.sp, lineHeight = 28.sp)
                    JournalIcon("chevron_right",19.dp,labelColor)
                }
                Text("已收藏 ${world.unlocks.size} / ${Keepsake.entries.size}",
                    color=labelColor, fontSize=13.sp,lineHeight=18.sp)
                Box(Modifier.heightIn(min=42.dp).clickable(role=Role.Button) { stats=true }
                    .journalDescription("查看累计足迹"), contentAlignment = Alignment.CenterStart) {
                    Text("Lv.${rank.level}  ·  $total 处足迹",
                        Modifier.background(palette.surface.copy(alpha=.94f),RoundedCornerShape(50))
                            .padding(horizontal=10.dp,vertical=4.dp),
                        fontSize=12.sp,lineHeight=17.sp,color=palette.ink,fontWeight=FontWeight.Medium)
                }
            }
        }
    }
    fun visit(date: LocalDate) {
        open = false
        stats = false
        onCalendar(date)
    }
    if (open) {
        GrowthGallery(world,now.hour, ready, { open=false }, { stats=true }, { visit(it) },
            chooseScene = {
                save("scene",it.key,world.copy(scene=it))
            },
            decorate = { place, key ->
                save(place.key,key,world.copy(layout=world.layout + (place to key)))
            })
    }
    if (stats) {
        FootprintStats(db, total, state.value?.activeDays, { stats=false }) { visit(day) }
    }
}

@Composable
private fun FootprintStats(db: AppDb, total: Int, days: Int?, close: () -> Unit, visit: () -> Unit) {
    val rank = chapterRank(total)
    val palette = JournalPalette
    val totals = remember(db, LocalRevision.current) { db.query("""SELECT
        (SELECT count(*) FROM notes WHERE deleted_at IS NULL) notes,
        (SELECT count(*) FROM adventure_logs WHERE deleted_at IS NULL AND status='completed') stamps,
        coalesce(sum(actual_minutes),0) minutes FROM study_sessions
        WHERE deleted_at IS NULL AND record_state='saved'""").single() }
    AlertDialog(onDismissRequest=close, title={Text("Lv.${rank.level}  ${rank.name}")},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("累计 $total 处足迹" + (days?.let { "  ·  $it 个记录日" } ?: ""))
                Text("手记   ${totals["notes"]} 条")
                Text("学习   ${fixedMinutes(totals.studyNumber("minutes"),1)} 分钟")
                Text("冒险   ${totals["stamps"]} 枚印章")
                if (rank.level < 6) {
                    LinearProgressIndicator(progress={
                        ((total-rank.start).toFloat()/(rank.end-rank.start)).coerceIn(0f,1f)
                    }, modifier=Modifier.fillMaxWidth())
                    Text("再留下 ${rank.end-total} 处足迹，就到下一站。")
                }
                Text("足迹按手记、学习和冒险的条数累计。只记下心情、精力或回看，也算走过一天。",
                    color=palette.muted,fontSize=13.sp,lineHeight=20.sp)
            }
        },
        confirmButton={TextButton(visit){Text("翻看足迹")}},
        dismissButton={TextButton(close){Text("关闭")}})
}

@Composable
private fun GrowthGallery(
    world: GrowthWorld, hour: Int, ready: Boolean, close: () -> Unit, stats: () -> Unit,
    visit: (LocalDate) -> Unit, chooseScene: (GrowthScene) -> Unit, decorate: (Place, String) -> Unit
) {
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var slot by rememberSaveable { mutableStateOf<String?>(null) }
    val map = world.scene == GrowthScene.Map
    val palette = JournalPalette
    val select: (Keepsake) -> Unit = { detail=it.key }
    val arrange: (Place) -> Unit = { slot=it.key }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize(),color=palette.paper) {
            Column(Modifier.safeDrawingPadding().wrapContentWidth().widthIn(max=660.dp).fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(start=20.dp,end=8.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text("成长世界",Modifier.weight(1f),fontSize=21.sp,fontWeight=FontWeight.Bold)
                    TextButton(stats) { Text("累计足迹") }
                    IconButton(close,Modifier.journalDescription("关闭成长世界")) {
                        JournalIcon("close",20.dp)
                    }
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                    .padding(start=16.dp,end=16.dp,bottom=32.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        GrowthScene.entries.forEachIndexed { i, scene ->
                            SegmentedButton(
                                selected=world.scene==scene,enabled=ready,
                                onClick={ if(world.scene!=scene) chooseScene(scene) },
                                shape=SegmentedButtonDefaults.itemShape(i,2)
                            ) { Text(scene.title) }
                        }
                    }
                    Surface(Modifier.fillMaxWidth().aspectRatio(640f/420), shape=RoundedCornerShape(22.dp)) {
                        BoxWithConstraints {
                            WorldArtwork(world,hour,Modifier.matchParentSize())
                            val artWidth = maxWidth
                            val artHeight = maxHeight
                            @Composable
                            fun target(x: Int, y: Int, label: String, action: () -> Unit) {
                                val half = 24.dp
                                Box(Modifier.offset(
                                    x=(artWidth*(x/640f)-half).coerceIn(0.dp,(artWidth-48.dp).coerceAtLeast(0.dp)),
                                    y=(artHeight*(y/420f)-half).coerceIn(0.dp,(artHeight-48.dp).coerceAtLeast(0.dp))
                                ).size(48.dp).clickable(role=Role.Button,onClick=action)
                                    .journalDescription(label), contentAlignment=Alignment.TopEnd) {
                                    Box(Modifier.padding(5.dp).size(13.dp)
                                        .background(Color(0xff17564f),CircleShape)
                                        .border(1.5.dp,Color.White,CircleShape),
                                        contentAlignment=Alignment.Center) {
                                        Box(Modifier.size(4.dp).background(Color.White,CircleShape))
                                    }
                                }
                            }
                            if (map) {
                                for (item in world.unlocks.keys) {
                                    target(item.x,item.y,"查看${item.landmark}") { select(item) }
                                }
                            } else {
                                for (place in Place.entries) {
                                    target(place.x,place.y,"布置${place.title}") { arrange(place) }
                                }
                            }
                        }
                    }
                    Text("走过 ${world.activeDays} 天  ·  收藏 ${world.unlocks.size} / ${Keepsake.entries.size}",
                        fontSize=18.sp,fontWeight=FontWeight.Bold)
                    Text(when {
                        !ready -> "正在整理足迹…"
                        world.activeDays==0 -> "留下手记、学习或冒险，记下心情、精力或回看，都能走出第一步。"
                        map -> "点地标查看它的来历。一天走一步，歇一阵再回来也没关系。"
                        else -> "点小屋里的圆点来布置。换一幅风景，窗外的景色也会变。"
                    }, fontSize=14.sp,lineHeight=21.sp,color=palette.muted)
                    if (map) {
                        for (item in Keepsake.entries.sortedByDescending { it in world.unlocks }) {
                            val earned = item in world.unlocks
                            GalleryRow(item.landmark,item.condition,
                                if (earned) "查看" else "未点亮",earned) { select(item) }
                        }
                    } else {
                        for (place in Place.entries) {
                            val item = world.at(place)
                            val caption = item?.objectName ?: if (world.layout[place]=="hidden") "已收起" else "暂时空着"
                            GalleryRow(place.title, caption, "布置", ready) { arrange(place) }
                        }
                        Text("我的收藏",fontSize=17.sp,fontWeight=FontWeight.Bold)
                        for (item in Keepsake.entries.sortedByDescending { it in world.unlocks }) {
                            val earned = item in world.unlocks
                            GalleryRow(item.objectName, item.condition,
                                if (earned) "查看" else "未收藏",earned) { select(item) }
                        }
                    }
                }
            }
        }
        val place = Place.entries.find { it.key==slot }
        if (ready && place!=null) {
            val explicit = world.layout[place].orEmpty()
            val current = world.at(place)
            val items = Keepsake.entries.filter { it.place==place }
            AlertDialog(onDismissRequest={slot=null},title={Text("布置${place.title}")},
                text={
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(if(current==null) "这里暂时空着" else "正在展示 · ${current.objectName}")
                        if (current!=null) TextButton({ select(current) }) { Text("查看相关经历") }
                        GalleryRow("自动布置","展示新获得的收藏",if (explicit.isBlank()) "已选" else "启用",true) {
                            decorate(place,"")
                            slot=null
                        }
                        for (item in items) {
                            val unlocked = item in world.unlocks
                            val action = when {
                                !unlocked -> "未收藏"
                                explicit==item.key -> "已选"
                                else -> "摆放"
                            }
                            GalleryRow(item.objectName,item.condition,action,unlocked) {
                                decorate(place,item.key)
                                slot=null
                            }
                        }
                    }
                },
                confirmButton={TextButton({slot=null}){Text("关闭")}},
                dismissButton={TextButton({decorate(place,"hidden");slot=null}){Text("收起物品")}})
        }
        val item = Keepsake.entries.find { it.key==detail }
        if (ready && item!=null) {
            val matching = remember(item,world) { world.matchingDays(item) }
            val earned = world.unlocks[item]?.takeIf { it in matching }
            val recent = matching.asReversed().filter { it!=earned }.take(5)
            AlertDialog(onDismissRequest={detail=null},
                title={ Text(if (map) item.landmark else item.objectName) },
                text={
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(item.condition,fontWeight=FontWeight.Bold)
                        Text("山野 · ${item.landmark}    小屋 · ${item.place.title}的${item.objectName}",
                            color=palette.muted,fontSize=13.sp)
                        if (earned!=null) {
                            TextButton({visit(earned)}){Text("查看点亮那天 · $earned")}
                        }
                        if (recent.isNotEmpty()) {
                            Text("相关记录日",color=palette.muted,fontSize=13.sp)
                            recent.forEach { date ->
                                TextButton({visit(date)}) { Text("$date  ${weekdayZh(date)}   ›") }
                            }
                        }
                        if (matching.isEmpty()) Text("相关记录已不在本机，收藏仍然保留。")
                    }
                },
                confirmButton={TextButton({detail=null}) { Text("关闭") }},
                dismissButton={
                    if (!map && item in world.unlocks) TextButton({
                        decorate(item.place,item.key)
                        detail=null
                        slot=null
                    }) { Text("摆到${item.place.title}") }
                })
        }
    }
}

@Composable
private fun GalleryRow(title: String, caption: String, action: String, enabled: Boolean, click: () -> Unit) {
    val palette = JournalPalette
    Surface(Modifier.fillMaxWidth().clickable(enabled=enabled,role=Role.Button,onClick=click),
        shape=RoundedCornerShape(15.dp),color=if(enabled) palette.surface else palette.surfaceWarm) {
        Row(Modifier.padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end=6.dp)) {
                Text(title,fontWeight=FontWeight.SemiBold,color=if(enabled) palette.ink else palette.muted)
                Text(caption,fontSize=13.sp,lineHeight=19.sp,color=palette.muted)
            }
            Text(action,fontSize=13.sp,color=if(enabled) palette.pine else palette.muted)
            if (enabled) JournalIcon("chevron_right",16.dp,palette.pine)
        }
    }
}
